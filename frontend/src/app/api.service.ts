import { HttpClient } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import {
  AskResponse,
  ConversationDetail,
  ConversationSummary,
  FeedbackRating,
  FeedbackResponse,
  IngestResponse,
  SearchMode,
} from './models';

@Injectable({ providedIn: 'root' })
export class ApiService {
  private readonly http = inject(HttpClient);

  ask(question: string, conversationId?: number | null, mode: SearchMode = 'hybrid') {
    const body = conversationId ? { question, conversationId, mode } : { question, mode };
    return this.http.post<AskResponse>('/ask', body);
  }

  listConversations() {
    return this.http.get<ConversationSummary[]>('/conversations');
  }

  getConversation(id: number) {
    return this.http.get<ConversationDetail>(`/conversations/${id}`);
  }

  rateMessage(messageId: number, rating: FeedbackRating, comment?: string) {
    const trimmed = comment?.trim();
    const body = trimmed ? { rating, comment: trimmed } : { rating };
    return this.http.post<FeedbackResponse>(`/messages/${messageId}/feedback`, body);
  }

  uploadDocument(file: File, groups: string[]) {
    const form = new FormData();
    form.append('file', file);
    for (const group of groups) {
      form.append('groups', group);
    }
    return this.http.post<IngestResponse>('/documents/upload', form);
  }
}
