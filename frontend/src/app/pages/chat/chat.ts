import { Component, OnInit, inject, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { RouterLink } from '@angular/router';
import { ApiService } from '../../api.service';
import { AuthService } from '../../auth.service';
import { ConversationSummary, FeedbackRating, MessageItem, SearchMode } from '../../models';

@Component({
  selector: 'app-chat',
  imports: [FormsModule, RouterLink],
  templateUrl: './chat.html',
  styleUrl: './chat.css',
})
export class ChatPage implements OnInit {
  private readonly api = inject(ApiService);
  readonly auth = inject(AuthService);

  readonly conversations = signal<ConversationSummary[]>([]);
  readonly activeConversationId = signal<number | null>(null);
  readonly messages = signal<MessageItem[]>([]);
  readonly loadingList = signal(false);
  readonly loadingChat = signal(false);
  readonly sending = signal(false);
  readonly error = signal<string | null>(null);

  // Per-message feedback UI state
  readonly activeFeedbackMessageId = signal<number | null>(null);
  readonly pendingRating = signal<FeedbackRating>('UP');
  readonly feedbackComment = signal('');
  readonly savingFeedback = signal(false);
  readonly searchMode = signal<SearchMode>('hybrid');

  question = '';

  ngOnInit() {
    this.loadConversations();
  }

  loadConversations() {
    this.loadingList.set(true);
    this.api.listConversations().subscribe({
      next: (items) => {
        this.conversations.set(items);
        this.loadingList.set(false);
      },
      error: () => {
        this.loadingList.set(false);
      },
    });
  }

  startNewChat() {
    this.activeConversationId.set(null);
    this.messages.set([]);
    this.error.set(null);
    this.closeFeedback();
  }

  selectConversation(id: number) {
    if (this.activeConversationId() === id) return;
    this.loadingChat.set(true);
    this.error.set(null);
    this.closeFeedback();

    this.api.getConversation(id).subscribe({
      next: (detail) => {
        this.activeConversationId.set(detail.id);
        this.messages.set(detail.messages);
        this.loadingChat.set(false);
      },
      error: () => {
        this.error.set('Could not load conversation.');
        this.loadingChat.set(false);
      },
    });
  }

  sendQuestion() {
    const text = this.question.trim();
    if (!text || this.sending()) return;

    this.sending.set(true);
    this.error.set(null);
    const currentId = this.activeConversationId();

    this.api.ask(text, currentId, this.searchMode()).subscribe({
      next: (res) => {
        const newMessage: MessageItem = {
          id: res.messageId,
          question: text,
          answer: res.answer,
          sources: res.sources ?? [],
          rating: null,
          feedbackComment: null,
          ratedAt: null,
          createdAt: new Date().toISOString(),
        };
        this.activeConversationId.set(res.conversationId);
        this.messages.update((list) => [...list, newMessage]);
        this.question = '';
        this.sending.set(false);
        this.loadConversations();
      },
      error: () => {
        this.error.set('Failed to get an answer. Is the backend running?');
        this.sending.set(false);
      },
    });
  }

  openFeedback(message: MessageItem, rating: FeedbackRating) {
    this.activeFeedbackMessageId.set(message.id);
    this.pendingRating.set(rating);
    this.feedbackComment.set(message.feedbackComment ?? '');
  }

  closeFeedback() {
    this.activeFeedbackMessageId.set(null);
    this.feedbackComment.set('');
  }

  submitFeedback(messageId: number) {
    this.savingFeedback.set(true);
    this.api.rateMessage(messageId, this.pendingRating(), this.feedbackComment()).subscribe({
      next: (res) => {
        this.messages.update((list) =>
          list.map((m) =>
            m.id === messageId
              ? {
                  ...m,
                  rating: res.rating,
                  feedbackComment: res.comment,
                  ratedAt: res.ratedAt,
                }
              : m,
          ),
        );
        this.savingFeedback.set(false);
        this.closeFeedback();
      },
      error: () => {
        this.error.set('Could not save feedback.');
        this.savingFeedback.set(false);
      },
    });
  }

  logout() {
    this.auth.logout(true);
  }
}
