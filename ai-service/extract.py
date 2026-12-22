from docx import Document
from pypdf import PdfReader

def extract(path):
    """Return a list of (page_number, text)."""
    ext = path.lower().rsplit(".", 1)[-1]
    if ext == "pdf":
        return [(n, p.extract_text() or "") for n, p in enumerate(PdfReader(path).pages, start=1)]
    if ext == "docx":
        # paragraphs only: text inside tables is skipped for now
        return [(None, "\n".join(p.text for p in Document(path).paragraphs))]
    if ext == "txt":
        return [(None, open(path, encoding="utf-8").read())]
    raise ValueError("Only PDF, DOCX and TXT are supported")