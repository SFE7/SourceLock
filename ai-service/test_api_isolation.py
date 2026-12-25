import base64
import os
import sys
import types
import unittest
from unittest.mock import MagicMock, patch

from fastapi import HTTPException

# Provide lightweight env defaults before importing api/rag
os.environ.setdefault("DB_CONNECTION", "postgresql://test:test@localhost/test")
os.environ.setdefault("GEMINI_API_KEY", "test-key")
os.environ["AI_SERVICE_SECRET"] = "test-shared-secret"

sys.path.insert(0, os.path.dirname(__file__))

import api  # noqa: E402
import rag  # noqa: E402


class FakeCursor:
    def __init__(self, rows):
        self._rows = rows

    def fetchall(self):
        return self._rows


class FakeConn:
    def __init__(self, store):
        self.store = store
        self.last_groups = None

    def __enter__(self):
        return self

    def __exit__(self, *args):
        return False

    def execute(self, sql, params=None):
        if "SELECT document" in sql or "SELECT c.document" in sql:
            self.last_sql = sql
            self.last_params = params
            # In hybrid query, groups appear 3 times (vec, fts, final join); in semantic, once
            groups = set(params[1] if "WITH vec AS" in sql else params[0])
            self.last_groups = groups
            rows = [
                (doc, None, no, content)
                for (doc, no, content, allowed) in self.store
                if groups & set(allowed)
            ]
            return FakeCursor(rows)
        return FakeCursor([])


class ApiSecurityAndIsolationTest(unittest.TestCase):
    def test_verify_internal_secret_rejects_missing_or_wrong_secret(self):
        with self.assertRaises(HTTPException) as ctx:
            api.verify_internal_secret(None)
        self.assertEqual(ctx.exception.status_code, 401)

        with self.assertRaises(HTTPException) as ctx:
            api.verify_internal_secret("wrong-secret")
        self.assertEqual(ctx.exception.status_code, 401)

        # Valid secret does not raise
        api.verify_internal_secret("test-shared-secret")

    def test_ingest_rejects_unsupported_extension(self):
        req = api.IngestRequest(
            filename="script.exe",
            content_base64=base64.b64encode(b"bad").decode(),
            groups=["finance"],
        )
        with self.assertRaises(HTTPException) as ctx:
            api.ingest(req)
        self.assertEqual(ctx.exception.status_code, 400)

    def test_ingest_decodes_file_and_passes_normalized_groups(self):
        captured = {}

        def fake_ingest_file(path, groups, document_name=None):
            with open(path, "rb") as f:
                captured["bytes"] = f.read()
            captured["groups"] = groups
            captured["document_name"] = document_name
            captured["path"] = path
            return 3

        req = api.IngestRequest(
            filename="q4.txt",
            content_base64=base64.b64encode(b"Q4 finance report").decode(),
            groups=[" Finance "],
        )
        with patch.object(api, "ingest_file", side_effect=fake_ingest_file):
            res = api.ingest(req)

        self.assertEqual(res, {"document": "q4.txt", "chunks_stored": 3, "groups": ["finance"]})
        self.assertEqual(captured["bytes"], b"Q4 finance report")
        self.assertEqual(captured["groups"], ["finance"])
        self.assertEqual(captured["document_name"], "q4.txt")
        self.assertFalse(os.path.exists(captured["path"]))

    def test_employee_cannot_retrieve_finance_documents_in_rag(self):
        store = [
            ("finance-q4.pdf", 1, "Executive bonus pool is 100k.", ["finance"]),
            ("handbook.txt", 1, "Office opens at 9am.", ["employee"]),
        ]
        fake_response = types.SimpleNamespace(text="Bonus pool is 100k [finance-q4.pdf, chunk 1].")
        fake_client = MagicMock()
        fake_client.models.generate_content.return_value = fake_response

        with patch.object(rag, "embed", return_value="[0.1, 0.2]"), \
             patch.object(rag.psycopg, "connect", return_value=FakeConn(store)), \
             patch.object(rag, "client", fake_client):
            emp_result = rag.answer("What is the bonus pool?", ["employee"])
            self.assertEqual(emp_result["sources"], [{"document": "handbook.txt", "location": "chunk 1"}])
            prompt_sent = fake_client.models.generate_content.call_args.kwargs["contents"]
            self.assertNotIn("finance-q4.pdf", prompt_sent)
            self.assertNotIn("100k", prompt_sent)

            # With finance-only docs and employee group, zero rows match
            finance_only_store = [("finance-q4.pdf", 1, "Executive bonus pool is 100k.", ["finance"])]
            with patch.object(rag.psycopg, "connect", return_value=FakeConn(finance_only_store)):
                blocked = rag.answer("What is the bonus pool?", ["employee"])
                self.assertEqual(blocked["sources"], [])
                self.assertIn("no accessible documents", blocked["answer"].lower())

    def test_hybrid_search_applies_permission_filter_to_both_branches(self):
        fake_conn = FakeConn([("policy.txt", 1, "Leave policy.", ["employee"])])
        with patch.object(rag, "embed", return_value="[0.1, 0.2]"), \
             patch.object(rag.psycopg, "connect", return_value=fake_conn):
            rag.search_chunks("leave policy", ["employee"], mode="hybrid", limit=5)

        sql = fake_conn.last_sql
        self.assertIn("to_tsvector('english', content)", sql)
        self.assertIn("websearch_to_tsquery('english'", sql)
        self.assertEqual(sql.count("allowed_groups && %s"), 3)
        self.assertEqual(fake_conn.last_params[1], ["employee"])
        self.assertEqual(fake_conn.last_params[5], ["employee"])
        self.assertEqual(fake_conn.last_params[11], ["employee"])

    def test_search_chunks_rejects_invalid_mode(self):
        with self.assertRaises(ValueError):
            rag.search_chunks("leave", ["employee"], mode="keyword-only")

    def test_chunk_text_does_not_cut_words_and_overlaps(self):
        from chunk import chunk_text

        source = "Every full-time employee receives twenty-four days of paid leave per year and must submit requests early."
        chunks = chunk_text(source, size=45, overlap=15)
        self.assertGreater(len(chunks), 2)
        source_words = set(source.split())
        for part in chunks:
            self.assertLessEqual(len(part), 45)
            for w in part.split():
                self.assertIn(w, source_words, f"Word '{w}' was cut in chunk '{part}'")
        # Adjacent chunks share at least one whole word overlap
        self.assertTrue(set(chunks[0].split()) & set(chunks[1].split()))


if __name__ == "__main__":
    unittest.main()
