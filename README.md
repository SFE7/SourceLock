#### 🔒 [SourceLock](https://github.com/SFE7/SourceLock)

A permission-aware RAG assistant that lets teams query internal documents with strict group-level access control—ensuring users only retrieve answers and citations from documents they are authorized to see. Built with an Angular web app, a Spring Boot API, a FastAPI AI service, and PostgreSQL with pgvector.

> [!IMPORTANT]
> **Backend & AI-focused project — no focus on the frontend.**  
> The Angular UI is intentionally barebones and exists only as a demo shell to showcase the Spring Boot API, security model, and permission-aware RAG pipeline.

<p align="center">
  <img src="assets/sourcelock-chat.png" alt="SourceLock permission-aware RAG chat demo" width="100%">
</p>

<table>
  <tr>
    <td align="center" width="33%">
      <img src="assets/sourcelock-upload.gif" alt="SourceLock admin document upload and indexing" width="100%"><br>
      <sub><b>Admin upload & group tagging</b></sub>
    </td>
    <td align="center" width="33%">
      <img src="assets/sourcelock-isolation.gif" alt="SourceLock permission isolation between users" width="100%"><br>
      <sub><b>Permission isolation</b></sub>
    </td>
    <td align="center" width="33%">
      <img src="assets/sourcelock-history.gif" alt="SourceLock chat history and feedback" width="100%"><br>
      <sub><b>Citations, history & feedback</b></sub>
    </td>
  </tr>
</table>

**Key technologies & concepts:**
- Spring Boot REST API with JWT authentication, BCrypt, and Flyway migrations
- Angular web frontend with role-based UI and conversation history
- FastAPI AI service secured with internal secret (`X-Internal-Secret`)
- PostgreSQL 17 + `pgvector` hybrid search (cosine similarity + full-text search via RRF)
- Group-level access control enforced in SQL (`WHERE allowed_groups && groups`) before ranking
- Google Gemini (`gemini-embedding-2` & `gemini-3.5-flash-lite`) for embeddings and grounded answers
- Docker Compose containerization (internal-only AI service, loopback-bound DB)