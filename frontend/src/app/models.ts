export interface AuthUser {
  username: string;
  role: 'USER' | 'ADMIN';
  groups: string[];
}

export interface LoginResponse extends AuthUser {
  token: string;
  tokenType: string;
  expiresIn: number;
}

export interface SourceCitation {
  document: string;
  location: string;
}

export type FeedbackRating = 'UP' | 'DOWN';
export type SearchMode = 'semantic' | 'hybrid';

export interface AskResponse {
  conversationId: number;
  messageId: number;
  answer: string;
  sources: SourceCitation[];
}

export interface ConversationSummary {
  id: number;
  title: string;
  createdAt: string;
  messageCount: number;
}

export interface MessageItem {
  id: number;
  question: string;
  answer: string;
  sources: SourceCitation[];
  rating: FeedbackRating | null;
  feedbackComment: string | null;
  ratedAt: string | null;
  createdAt: string;
}

export interface ConversationDetail {
  id: number;
  title: string;
  createdAt: string;
  messages: MessageItem[];
}

export interface FeedbackResponse {
  messageId: number;
  rating: FeedbackRating;
  comment: string | null;
  ratedAt: string;
}

export interface IngestResponse {
  document: string;
  chunks_stored: number;
  groups: string[];
}
