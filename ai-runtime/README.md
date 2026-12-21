# ai-runtime/

Internal Python FastAPI inference service for **Hanoi Lens**. It is an **adapter only**: no business data, no database access, and no API exposed directly to the Android client. Only the Spring Boot backend calls it.

**Folder owners:**

- Nguyễn Minh Hoàng (`@NMH1203`) — Model 1, landmark image classification (DINOv2 `vit_base_patch14_dinov2.lvd142m`, returns `landmarkId` + `confidence`, or `UNKNOWN`)
- Nguyễn Minh Lương (`@luongnm23ba14184-lgtm`) — Model 2, historical RAG (answers strictly from retrieved evidence, with citations)

## Local Setup (No Google Colab required)

1. **Install dependencies:**

   ```powershell
   cd ai-runtime
   python -m pip install -r requirements.txt
   ```

2. **Place the trained Model 1 checkpoint (`*.pt` is gitignored):**

   Download `best_hanoilens_dinov2_multilabel.pt` from Google Drive (`/MyDrive/Dataset/Hanoilens/best_hanoilens_dinov2_multilabel.pt`) into:

   ```text
   ai-runtime/models/best_hanoilens_dinov2_multilabel.pt
   ```

   *(Optional)* Copy `.env.example` to `.env` if you want to customize `VISION_CHECKPOINT_PATH`, `VISION_CONFIDENCE_THRESHOLD` (default `0.75`), or `RAG_*` variables.

3. **Run the FastAPI server locally (port `8001`):**

   ```powershell
   cd ai-runtime
   python -m uvicorn app.main:app --host 127.0.0.1 --port 8001 --reload
   ```

   - Interactive Swagger UI (for local upload testing): http://127.0.0.1:8001/docs
   - Health check: `GET http://127.0.0.1:8001/health`
   - Vision readiness: `GET http://127.0.0.1:8001/internal/vision/status`

4. **Run contract tests:**

   ```powershell
   cd ai-runtime
   python -m pytest -v
   ```

## Internal Endpoints (Called by Spring Boot Backend `T36`)

- `POST /internal/vision/classify` — JSON body `{ "imageBase64": "...", "destinationId": "..." }` -> returns `{ "result": "RECOGNIZED" | "UNKNOWN", "landmarkId": "<uuid>" | null, "confidence": 0.96, ... }`
- `POST /internal/vision/classify-upload` — `multipart/form-data` (`file`) for direct binary upload or local Swagger UI testing
- `POST /internal/rag/embed` / `POST /internal/rag/answer` — Embedding and grounded historical Q&A
