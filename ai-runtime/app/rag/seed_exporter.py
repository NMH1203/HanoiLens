"""Export heritage_sources.json into pgvector SQL seed file (seed_knowledge_chunks.sql)."""

from __future__ import annotations

import json
import uuid
from pathlib import Path

from app.rag.embedder import chunk_document, embed_texts

ROOT_DIR = Path(__file__).resolve().parents[2]
SOURCES_PATH = ROOT_DIR / "data" / "heritage_sources.json"
OUTPUT_SQL_PATH = ROOT_DIR / "data" / "seed_knowledge_chunks.sql"

# Map slug trong heritage_sources.json sang đúng slug của bảng destinations (V9)
SLUG_TO_V9_DEST_SLUG = {
    "ho-hoan-kiem": "ho-hoan-kiem-den-ngoc-son",
    "cot-co-ha-noi": "hoang-thanh-thang-long",
}


def _sql_escape(value: str | None) -> str:
    if value is None:
        return "NULL"
    return "'" + value.replace("'", "''") + "'"


def export_seed_sql() -> None:
    sources = json.loads(SOURCES_PATH.read_text(encoding="utf-8"))
    lines = [
        "-- Auto-generated pgvector seed for knowledge_chunks (T34)",
        "-- Matches V5__knowledge_and_rag.sql and V9__seed_hanoi_heritage_destinations.sql",
        "",
    ]

    total_chunks = 0
    for item in sources:
        if not item.get("is_approved", True):
            continue

        raw_slug = item["destination_slug"]
        dest_slug = SLUG_TO_V9_DEST_SLUG.get(raw_slug, raw_slug)
        chunks = chunk_document(item["content"])
        if not chunks:
            continue

        vectors = embed_texts(chunks)
        for idx, (chunk_text, vec) in enumerate(zip(chunks, vectors)):
            chunk_uuid = str(uuid.uuid5(uuid.NAMESPACE_DNS, f"{item['source_id']}#{idx}"))
            vec_literal = "[" + ",".join(f"{x:.6f}" for x in vec) + "]"

            stmt = (
                "INSERT INTO knowledge_chunks "
                "(id, destination_id, landmark_id, content, embedding, source_title, source_url)\n"
                f"SELECT { _sql_escape(chunk_uuid) }::uuid, d.id, NULL, "
                f"{ _sql_escape(chunk_text) }, '{vec_literal}'::vector(768), "
                f"{ _sql_escape(item['source_title']) }, { _sql_escape(item.get('source_url')) }\n"
                f"FROM destinations d WHERE d.slug = { _sql_escape(dest_slug) }\n"
                "ON CONFLICT (id) DO NOTHING;\n"
            )
            lines.append(stmt)
            total_chunks += 1

    OUTPUT_SQL_PATH.write_text("\n".join(lines), encoding="utf-8")
    print(f"Da xuat thanh cong {total_chunks} chunks vao: {OUTPUT_SQL_PATH}")


if __name__ == "__main__":
    export_seed_sql()