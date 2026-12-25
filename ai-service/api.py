from fastapi import FastAPI
from pydantic import BaseModel
from rag import answer

app = FastAPI(title="SourceLock AI service")

class Question(BaseModel):
    question: str
    groups: list[str]

@app.post("/ask")
def ask(body: Question):
    return answer(body.question, body.groups)
