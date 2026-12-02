import { HttpClient } from '@angular/common/http';
import { inject, Injectable } from '@angular/core';
import { switchMap } from 'rxjs';

export interface ChatUser {
  id: string;
  username: string;
  displayName: string;
  avatarUrl: string | null;
}

export interface ChatConversation {
  id: string;
  type: 'DIRECT' | 'GROUP';
  title: string | null;
  participants: ChatUser[];
}

export interface ChatMessage {
  id: string;
  conversationId: string;
  senderId: string;
  clientMessageId: string;
  text: string | null;
  replyToId: string | null;
  sentAt: string;
  deletedAt: string | null;
}

export interface ChatHistory {
  messages: ChatMessage[];
  nextBefore: string | null;
}

@Injectable({ providedIn: 'root' })
export class ChatApi {
  private readonly http = inject(HttpClient);
  private readonly root = '/api/chat';

  me() {
    return this.http.get<ChatUser>(this.root + '/me');
  }

  users(search: string) {
    return this.http.get<ChatUser[]>(this.root + '/users', { params: { search } });
  }

  conversations(offset = 0, limit = 25) {
    return this.http.get<ChatConversation[]>(this.root + '/conversations', { params: { offset, limit } });
  }

  create(type: ChatConversation['type'], participantIds: string[], title?: string) {
    return this.post<ChatConversation>('/conversations', { type, participantIds, title });
  }

  history(conversationId: string, before?: string, limit = 50) {
    return this.http.get<ChatHistory>(this.root + this.messages(conversationId), {
      params: before ? { before, limit } : { limit },
    });
  }

  send(conversationId: string, text: string, clientMessageId: string, replyToId?: string) {
    return this.post<ChatMessage>(this.messages(conversationId), { text, clientMessageId, replyToId });
  }

  live(onMessage: (message: ChatMessage) => void): WebSocket {
    const url = new URL('/ws/chat', location.href);
    url.protocol = url.protocol === 'https:' ? 'wss:' : 'ws:';
    const socket = new WebSocket(url);
    socket.addEventListener('message', event => onMessage(JSON.parse(event.data) as ChatMessage));
    return socket;
  }

  private messages(conversationId: string) {
    return '/conversations/' + encodeURIComponent(conversationId) + '/messages';
  }

  private post<T>(path: string, body: unknown) {
    return this.http.get<{ headerName: string; token: string }>(this.root + '/csrf').pipe(
      switchMap(({ headerName, token }) =>
        this.http.post<T>(this.root + path, body, { headers: { [headerName]: token } }),
      ),
    );
  }
}
