# DocuQuery: Document Q&A System (RAG-Based Assistant)

DocuQuery is a highly performant, serverless **Retrieval-Augmented Generation (RAG) Document Q&A Assistant** built with Kotlin, Jetpack Compose, Room DB, and the Gemini API. It allows users to import text files or PDFs, index them locally, and query them with natural language.

## 🚀 Key Features

- **Multi-Format Document Import**: Support for plain text (`.txt`, `.md`) files and complex PDF (`.pdf`) documents.
- **Gemini Vision OCR for PDFs**: Leverages Android's native `PdfRenderer` to convert PDF pages to high-resolution images, passing them page-by-page to `gemini-3.5-flash` for high-fidelity OCR. This accurately captures text from both digitally created and scanned PDFs.
- **Client-Side Vector Indexing**: Chunks document text into contextual blocks (~600 characters with overlap) and obtains 768-dimensional embeddings via `text-embedding-004`.
- **Local Vector Search**: Runs high-speed cosine similarity computations on the device to retrieve the top matching document chunks corresponding to user questions.
- **Generative Synthesis**: Feeds matched local chunks as ground-truth context into a targeted system prompt for `gemini-3.5-flash` to craft perfect, grounded answers.
- **Detailed Citations**: Interactive UI elements display exactly which document pages and segments contributed to the response, along with computed similarity scores.
- **Local SQLite/Room Storage**: Persists documents, chunks, embeddings, and full chat sessions completely on-device.

---

## 🛠 Architecture & Tech Stack

```
[User Import] ──► [PdfRenderer/Text Reader] ──► [Chunker] ──► [Gemini Embeddings]
                                                                      │
                                                                      ▼
[User Query]  ──► [Query Embedding] ◄── [Local Cosine Similarity] ◄── [Room SQLite]
      │                   │
      ▼                   ▼
[gemini-3.5-flash] ◄── [Context Injection]
      │
      ▼
[Grounded Answer]
```

- **Runtime & UI**: Kotlin, Jetpack Compose, Material Design 3.
- **Local Database**: Room DB for entities (`documents`, `chunks`, `chat_messages`).
- **Networking**: Retrofit & OkHttp with configured 60s timeouts for large document processing.
- **JSON Converter**: Moshi.

---

## 🔑 Setup & API Configuration

To respect privacy and comply with Android security standards, **DocuQuery does not hardcode any sensitive credentials.**

1. Open **Google AI Studio**.
2. Navigate to the **Secrets panel** in the UI.
3. Configure your **`GEMINI_API_KEY`** secret.
4. Build and run the application! The Secrets Gradle Plugin automatically reads and injects your API key securely from `.env` at build time.

> ⚠️ **APK Security Notice**: Android application packages can be decompiled, and BuildConfig keys extracted. Do not share generated debug APKs publicly if they contain private, production API keys.

---

## 📱 How to Use

1. **Manage Documents**:
   - In the **Documents** tab, tap **Import TXT/PDF** to select a file from your device, or **Paste Text** to manually insert notes.
   - Wait a moment for indexing. The state transitions: `INDEXING` ➔ `READY`.
2. **Context Selection**:
   - Above the chat panel, choose which specific documents should act as the knowledge base, or leave them unselected to query across all of them simultaneously.
3. **Conversational Search**:
   - Enter your question in the chat input and tap Send.
   - Click **View RAG Sources** below any response to inspect the exact segments matching your query.
