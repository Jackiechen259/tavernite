package com.stmobile.feature.characters

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.stmobile.core.model.Character
import com.stmobile.core.model.EngineStatus
import com.stmobile.core.repository.CharacterRepository
import com.stmobile.core.repository.EngineSyncRepository
import com.stmobile.core.stengine.EngineCommand
import com.stmobile.core.stengine.EngineController
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import javax.inject.Inject

@HiltViewModel
class CharactersViewModel @Inject constructor(
    private val repository: CharacterRepository,
    private val controller: EngineController,
    sync: EngineSyncRepository,
    private val httpClient: OkHttpClient,
    @ApplicationContext private val context: Context
) : ViewModel() {

    private val allCharacters: StateFlow<List<Character>> = repository.observeCharacters()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val tags: StateFlow<List<String>> = allCharacters
        .map { list -> list.flatMap { it.tags }.distinct().sorted() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val selectedTag = MutableStateFlow<String?>(null)
    val activeTag: StateFlow<String?> = selectedTag.asStateFlow()

    private val query = MutableStateFlow("")
    val searchQuery: StateFlow<String> = query.asStateFlow()

    val characters: StateFlow<List<Character>> = combine(
        allCharacters,
        selectedTag,
        query
    ) { list, tag, queryText ->
        list.filter { character ->
            (tag == null || tag in character.tags) &&
                (queryText.isBlank() || character.name.contains(queryText, ignoreCase = true))
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val status: StateFlow<EngineStatus> = controller.status
    val localOrigin: StateFlow<String?> = controller.localOrigin

    private val _importing = MutableStateFlow(false)
    val importing: StateFlow<Boolean> = _importing.asStateFlow()

    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    init {
        sync.ensureStarted()
    }

    fun selectTag(tag: String?) {
        selectedTag.value = tag
    }

    fun onQueryChange(value: String) {
        query.value = value
    }

    fun clearMessage() {
        _message.value = null
    }

    fun refresh() {
        controller.send(EngineCommand.REQUEST_CHARACTERS)
    }

    fun importCharacter(uri: Uri) {
        val origin = controller.localOrigin.value
        if (origin.isNullOrBlank()) {
            _message.value = "请先连接 SillyTavern 服务器"
            return
        }
        viewModelScope.launch {
            _importing.value = true
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val fileName = displayName(uri)
                    val mime = context.contentResolver.getType(uri)
                        ?: guessMime(fileName)
                    val bytes = context.contentResolver.openInputStream(uri)
                        ?.use { it.readBytes() }
                        ?: throw IOException("无法读取文件")
                    if (bytes.size > MAX_IMPORT_BYTES) {
                        throw IOException("文件过大（上限 20 MB）")
                    }
                    val fileType = when {
                        fileName.endsWith(".json", ignoreCase = true) ||
                            mime.contains("json") -> "json"
                        else -> "png"
                    }
                    val body = MultipartBody.Builder()
                        .setType(MultipartBody.FORM)
                        .addFormDataPart(
                            "avatar",
                            fileName,
                            bytes.toRequestBody(mime.toMediaTypeOrNull())
                        )
                        .addFormDataPart("file_type", fileType)
                        .build()
                    val request = Request.Builder()
                        .url(origin + "api/characters/import")
                        .post(body)
                        .build()
                    httpClient.newCall(request).execute().use { response ->
                        if (!response.isSuccessful) {
                            val detail = response.body?.string()?.take(180).orEmpty()
                            throw IOException("导入失败 HTTP ${response.code} $detail")
                        }
                    }
                }
            }
            _importing.value = false
            result.onSuccess {
                _message.value = "角色卡已导入，正在同步…"
                controller.send(EngineCommand.REQUEST_CHARACTERS)
            }.onFailure {
                _message.value = it.message ?: "导入失败"
            }
        }
    }

    private fun displayName(uri: Uri): String {
        val projection = arrayOf(OpenableColumns.DISPLAY_NAME)
        val fromProvider = runCatching {
            context.contentResolver.query(uri, projection, null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }
        }.getOrNull()
        return fromProvider ?: uri.lastPathSegment ?: "character.png"
    }

    private fun guessMime(fileName: String): String =
        if (fileName.endsWith(".json", ignoreCase = true)) "application/json" else "image/png"

    companion object {
        private const val MAX_IMPORT_BYTES = 20 * 1024 * 1024
    }
}
