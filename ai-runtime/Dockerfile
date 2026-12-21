FROM python:3.12-slim

WORKDIR /app

ENV PYTHONDONTWRITEBYTECODE=1 \
    PYTHONUNBUFFERED=1 \
    HF_HOME=/root/.cache/huggingface

COPY requirements.txt .
RUN pip install --no-cache-dir --extra-index-url https://download.pytorch.org/whl/cpu -r requirements.txt

COPY . .

EXPOSE 8001

# Use --http h11 so Java HttpClient's default HTTP/2 h2c upgrade header does not break POST bodies.
CMD ["uvicorn", "app.main:app", "--host", "0.0.0.0", "--port", "8001", "--http", "h11"]
