package com.example.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch

class DocQaViewModel(
    application: Application,
    private val repository: DocumentRepository
) : AndroidViewModel(application) {

    val documents: StateFlow<List<DocumentEntity>> = repository.allDocuments
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val messages: StateFlow<List<ChatEntity>> = repository.allMessages
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _selectedDocIds = MutableStateFlow<Set<Int>>(emptySet())
    val selectedDocIds: StateFlow<Set<Int>> = _selectedDocIds.asStateFlow()

    private val _isImporting = MutableStateFlow(false)
    val isImporting: StateFlow<Boolean> = _isImporting.asStateFlow()

    private val _isGenerating = MutableStateFlow(false)
    val isGenerating: StateFlow<Boolean> = _isGenerating.asStateFlow()

    private val _importError = MutableStateFlow<String?>(null)
    val importError: StateFlow<String?> = _importError.asStateFlow()

    fun toggleDocumentSelection(docId: Int) {
        _selectedDocIds.update { current ->
            if (current.contains(docId)) current - docId else current + docId
        }
    }

    fun selectAllDocuments(docIds: List<Int>) {
        _selectedDocIds.value = docIds.toSet()
    }

    fun deselectAllDocuments() {
        _selectedDocIds.value = emptySet()
    }

    fun importManualDocument(title: String, content: String) {
        viewModelScope.launch {
            _isImporting.value = true
            _importError.value = null
            try {
                repository.importManualDocument(title, content)
            } catch (e: Exception) {
                _importError.value = e.message
            } finally {
                _isImporting.value = false
            }
        }
    }

    fun importUriDocument(uri: Uri, fileName: String) {
        viewModelScope.launch {
            _isImporting.value = true
            _importError.value = null
            try {
                repository.importDocumentFromUri(uri, fileName)
            } catch (e: Exception) {
                _importError.value = e.message
            } finally {
                _isImporting.value = false
            }
        }
    }

    fun deleteDocument(doc: DocumentEntity) {
        viewModelScope.launch {
            repository.deleteDocument(doc)
            _selectedDocIds.update { it - doc.id }
        }
    }

    fun askQuestion(question: String) {
        if (question.isBlank()) return
        viewModelScope.launch {
            _isGenerating.value = true
            try {
                repository.askAssistant(question, _selectedDocIds.value.toList())
            } finally {
                _isGenerating.value = false
            }
        }
    }

    fun clearHistory() {
        viewModelScope.launch {
            repository.clearChatHistory()
        }
    }

    fun clearImportError() {
        _importError.value = null
    }

    class Factory(private val application: Application) : ViewModelProvider.Factory {
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            if (modelClass.isAssignableFrom(DocQaViewModel::class.java)) {
                val db = AppDatabase.getDatabase(application)
                val repo = DocumentRepository(
                    application,
                    db.documentDao(),
                    db.chunkDao(),
                    db.chatDao()
                )
                @Suppress("UNCHECKED_CAST")
                return DocQaViewModel(application, repo) as T
            }
            throw IllegalArgumentException("Unknown ViewModel class")
        }
    }
}
