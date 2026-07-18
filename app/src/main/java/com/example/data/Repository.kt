package com.example.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.util.Log
import com.example.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import kotlin.math.sqrt

class DocumentRepository(
    private val context: Context,
    private val documentDao: DocumentDao,
    private val chunkDao: ChunkDao,
    private val chatDao: ChatDao
) {
    val allDocuments: Flow<List<DocumentEntity>> = documentDao.getAllDocuments()
    val allMessages: Flow<List<ChatEntity>> = chatDao.getAllMessages()

    // Retrieve active API Key from BuildConfig
    private val apiKey: String
        get() = BuildConfig.GEMINI_API_KEY

    /**
     * Parse a text document manually pasted or entered by the user
     */
    suspend fun importManualDocument(title: String, content: String) = withContext(Dispatchers.IO) {
        val docId = documentDao.insertDocument(
            DocumentEntity(
                title = title,
                content = content,
                charCount = content.length,
                indexStatus = "INDEXING"
            )
        ).toInt()

        try {
            indexDocumentContent(docId, title, content)
        } catch (e: Exception) {
            Log.e("Repository", "Indexing manual document failed", e)
            val doc = documentDao.getDocumentById(docId)
            if (doc != null) {
                documentDao.updateDocument(doc.copy(indexStatus = "ERROR", indexError = e.message))
            }
        }
    }

    /**
     * Import a document from an external file Uri (.txt, .md, or .pdf)
     */
    suspend fun importDocumentFromUri(uri: Uri, fileName: String) = withContext(Dispatchers.IO) {
        val extension = fileName.substringAfterLast('.', "").lowercase()
        val contentResolver = context.contentResolver

        val docId = documentDao.insertDocument(
            DocumentEntity(
                title = fileName,
                content = "Extracting content...",
                charCount = 0,
                indexStatus = "INDEXING"
            )
        ).toInt()

        try {
            val extractedText = if (extension == "pdf") {
                extractTextFromPdfUsingGemini(uri)
            } else {
                contentResolver.openInputStream(uri)?.use { stream ->
                    stream.bufferedReader().readText()
                } ?: throw Exception("Could not open file stream")
            }

            if (extractedText.isBlank()) {
                throw Exception("No readable text found or extracted from the file.")
            }

            // Update document content
            val doc = documentDao.getDocumentById(docId)
            if (doc != null) {
                documentDao.updateDocument(
                    doc.copy(
                        content = extractedText,
                        charCount = extractedText.length
                    )
                )
            }

            indexDocumentContent(docId, fileName, extractedText)
        } catch (e: Exception) {
            Log.e("Repository", "Failed to import file $fileName", e)
            val doc = documentDao.getDocumentById(docId)
            if (doc != null) {
                documentDao.updateDocument(
                    doc.copy(
                        content = "Failed to parse file: ${e.message}",
                        indexStatus = "ERROR",
                        indexError = e.message
                    )
                )
            }
        }
    }

    /**
     * Extracts text page-by-page from a PDF using native PdfRenderer and Gemini Vision OCR
     */
    private suspend fun extractTextFromPdfUsingGemini(uri: Uri): String = withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        val fileDescriptor: ParcelFileDescriptor = resolver.openFileDescriptor(uri, "r")
            ?: throw Exception("Could not open PDF file descriptor")

        val pdfRenderer = PdfRenderer(fileDescriptor)
        val pageCount = pdfRenderer.pageCount
        val fullTextBuilder = StringBuilder()

        Log.d("Repository", "PDF loaded. Total pages: $pageCount")

        // Parse up to 10 pages for practicality and API limits in prototyping
        val maxPages = minOf(pageCount, 10)
        for (i in 0 until maxPages) {
            val page = pdfRenderer.openPage(i)
            
            // Create a bitmap with a reasonable density
            val width = (page.width * 1.5).toInt()
            val height = (page.height * 1.5).toInt()
            val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            
            page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
            page.close()

            // Convert bitmap to base64
            val base64Image = bitmapToBase64(bitmap)
            
            // Call Gemini OCR
            val textOnPage = performOcrWithGemini(base64Image, i + 1)
            fullTextBuilder.append("--- Page ${i + 1} ---\n")
            fullTextBuilder.append(textOnPage)
            fullTextBuilder.append("\n\n")
        }
        
        pdfRenderer.close()
        fileDescriptor.close()

        fullTextBuilder.toString()
    }

    private fun bitmapToBase64(bitmap: Bitmap): String {
        val outputStream = ByteArrayOutputStream()
        bitmap.compress(Bitmap.CompressFormat.JPEG, 80, outputStream)
        val byteArray = outputStream.toByteArray()
        return android.util.Base64.encodeToString(byteArray, android.util.Base64.NO_WRAP)
    }

    private suspend fun performOcrWithGemini(base64Image: String, pageNumber: Int): String {
        val request = GenerateContentRequest(
            contents = listOf(
                Content(
                    parts = listOf(
                        Part(text = "Extract and perform highly accurate OCR of all text from this PDF page image. Return ONLY the text verbatim. Do not summarize, interpret, or add commentary. If there's no text, reply with nothing."),
                        Part(inlineData = InlineData(mimeType = "image/jpeg", data = base64Image))
                    )
                )
            )
        )

        val response = RetrofitClient.service.generateContent(apiKey, request)
        return response.candidates?.firstOrNull()?.content?.parts?.firstOrNull()?.text
            ?: "No content on page $pageNumber"
    }

    /**
     * Chunk document content and retrieve embeddings for local vector storage
     */
    private suspend fun indexDocumentContent(docId: Int, title: String, content: String) = withContext(Dispatchers.IO) {
        val chunks = chunkText(content, chunkSize = 600, overlap = 100)
        val chunkEntities = mutableListOf<ChunkEntity>()

        Log.d("Repository", "Chunked document $title into ${chunks.size} chunks. Fetching embeddings...")

        for ((index, text) in chunks.withIndex()) {
            val embedding = fetchEmbedding(text)
            chunkEntities.add(ChunkEntity.fromEmbedding(docId, text, index, embedding))
        }

        // Insert chunks to DB
        chunkDao.insertChunks(chunkEntities)

        // Mark document as READY
        val doc = documentDao.getDocumentById(docId)
        if (doc != null) {
            documentDao.updateDocument(doc.copy(indexStatus = "READY"))
        }
        Log.d("Repository", "Document $title successfully indexed!")
    }

    private suspend fun fetchEmbedding(text: String): List<Float> {
        val request = EmbedContentRequest(content = Content.text(text))
        val response = RetrofitClient.service.embedContent(apiKey, request)
        return response.embedding.values
    }

    private fun chunkText(text: String, chunkSize: Int, overlap: Int): List<String> {
        if (text.isBlank()) return emptyList()
        val chunks = mutableListOf<String>()
        var start = 0
        while (start < text.length) {
            val end = minOf(start + chunkSize, text.length)
            val chunk = text.substring(start, end)
            chunks.add(chunk)
            if (end == text.length) break
            start += chunkSize - overlap
        }
        return chunks
    }

    /**
     * Deletes a document and automatically cascades deletes of its chunks
     */
    suspend fun deleteDocument(doc: DocumentEntity) = withContext(Dispatchers.IO) {
        documentDao.deleteDocument(doc)
    }

    suspend fun clearChatHistory() = withContext(Dispatchers.IO) {
        chatDao.clearHistory()
    }

    /**
     * Core RAG Pipeline: Question embedding -> Local Cosine Similarity -> Prompt injection -> Answer generation
     */
    suspend fun askAssistant(question: String, selectedDocIds: List<Int>) = withContext(Dispatchers.IO) {
        // Insert user message
        chatDao.insertMessage(ChatEntity.create("USER", question))

        try {
            // 1. Fetch query embedding
            val queryEmbedding = fetchEmbedding(question)

            // 2. Fetch all chunks
            val allChunks = chunkDao.getAllChunks().filter {
                selectedDocIds.isEmpty() || it.documentId in selectedDocIds
            }

            if (allChunks.isEmpty()) {
                chatDao.insertMessage(
                    ChatEntity.create(
                        "MODEL",
                        "I couldn't find any documents or matching indexed text. Please make sure you have added documents first, and that they are selected."
                    )
                )
                return@withContext
            }

            // 3. Compute cosine similarities
            val scoredChunks = allChunks.map { chunk ->
                val similarity = cosineSimilarity(queryEmbedding, chunk.getEmbedding())
                chunk to similarity
            }.sortedByDescending { it.second }

            // 4. Retrieve top matching chunks (up to 4)
            val topScored = scoredChunks.take(4)
            val contextBuilder = java.lang.StringBuilder()
            val sources = mutableListOf<String>()

            // Retrieve titles of documents
            val docIdToTitleMap = mutableMapOf<Int, String>()

            for ((chunk, score) in topScored) {
                val docTitle = docIdToTitleMap.getOrPut(chunk.documentId) {
                    documentDao.getDocumentById(chunk.documentId)?.title ?: "Unknown Doc"
                }
                contextBuilder.append("--- Source Document: $docTitle ---\n")
                contextBuilder.append(chunk.text)
                contextBuilder.append("\n\n")
                
                val sourceLabel = "$docTitle (Similarity: ${String.format("%.2f", score * 100)}%)"
                if (!sources.contains(sourceLabel)) {
                    sources.add(sourceLabel)
                }
            }

            val contextText = contextBuilder.toString()
            Log.d("Repository", "RAG Prompt context prepared from ${topScored.size} sources.")

            // 5. Query Gemini with local context injected
            val systemInstruction = "You are a professional Document Q&A Assistant. Your goal is to answer the user's question as accurately and comprehensively as possible, relying strictly and primarily on the provided Document Context. " +
                    "Always refer to source document titles when describing facts. If the answer cannot be found or inferred from the provided context, politely inform the user that the information is not available in the selected documents."

            val promptText = "Document Context:\n$contextText\n\nUser Question:\n$question\n\nAnswer:"

            val request = GenerateContentRequest(
                contents = listOf(Content.text(promptText)),
                systemInstruction = Content.text(systemInstruction)
            )

            val response = RetrofitClient.service.generateContent(apiKey, request)
            val answer = response.candidates?.firstOrNull()?.content?.parts?.firstOrNull()?.text
                ?: "I apologize, I wasn't able to construct a response. Please try again."

            // Save assistant message to local history
            chatDao.insertMessage(ChatEntity.create("MODEL", answer, sources))

        } catch (e: Exception) {
            Log.e("Repository", "RAG chat answer generation failed", e)
            chatDao.insertMessage(
                ChatEntity.create(
                    "MODEL",
                    "An error occurred while generating your answer: ${e.message}"
                )
            )
        }
    }

    /**
     * Compute cosine similarity between query vector and chunk vector
     */
    private fun cosineSimilarity(vectorA: List<Float>, vectorB: List<Float>): Float {
        if (vectorA.isEmpty() || vectorB.isEmpty()) return 0.0f
        var dotProduct = 0.0f
        var normA = 0.0f
        var normB = 0.0f
        for (i in vectorA.indices) {
            val valA = vectorA[i]
            val valB = if (i < vectorB.size) vectorB[i] else 0.0f
            dotProduct += valA * valB
            normA += valA * valA
            normB += valB * valB
        }
        if (normA == 0.0f || normB == 0.0f) return 0.0f
        return dotProduct / (sqrt(normA.toDouble()) * sqrt(normB.toDouble())).toFloat()
    }
}
