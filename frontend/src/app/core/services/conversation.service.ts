import { Injectable, signal, computed } from '@angular/core';
import { Conversation } from '../models/conversation.model';
import { Message } from '../models/chat.model';

const STORAGE_KEY = 'lumina_hr_conversations';

@Injectable({ providedIn: 'root' })
export class ConversationService {
  private _conversations = signal<Conversation[]>(this.load());
  private _activeId = signal<string | null>(null);

  readonly conversations = this._conversations.asReadonly();
  readonly activeConversation = computed(() => {
    const id = this._activeId();
    return id ? (this._conversations().find((c) => c.id === id) ?? null) : null;
  });
  readonly activeId = this._activeId.asReadonly();

  startNew(): void {
    const conv: Conversation = {
      id: crypto.randomUUID(),
      title: 'New Chat',
      messages: [],
      createdAt: new Date(),
      updatedAt: new Date(),
    };
    this._conversations.update((cs) => [conv, ...cs]);
    this._activeId.set(conv.id);
    this.persist();
  }

  setActive(id: string): void {
    this._activeId.set(id);
  }

  addMessage(message: Message): void {
    const id = this._activeId();
    if (!id) return;
    this._conversations.update((cs) =>
      cs.map((c) => {
        if (c.id !== id) return c;
        const isFirstUserMsg = c.messages.length === 0 && message.role === 'user';
        return {
          ...c,
          messages: [...c.messages, message],
          updatedAt: new Date(),
          title: isFirstUserMsg ? message.content.slice(0, 45) : c.title,
        };
      })
    );
    this.persist();
  }

  updateMessage(messageId: string, patch: Partial<Message>): void {
    const id = this._activeId();
    if (!id) return;
    this._conversations.update((cs) =>
      cs.map((c) => {
        if (c.id !== id) return c;
        return {
          ...c,
          messages: c.messages.map((m) =>
            m.id !== messageId ? m : { ...m, ...patch }
          ),
          updatedAt: new Date(),
        };
      })
    );
    this.persist();
  }

  private load(): Conversation[] {
    try {
      const raw = localStorage.getItem(STORAGE_KEY);
      if (!raw) return [];
      const data = JSON.parse(raw) as Conversation[];
      return data.map((c) => ({
        ...c,
        createdAt: new Date(c.createdAt),
        updatedAt: new Date(c.updatedAt),
        messages: c.messages.map((m) => ({ ...m, timestamp: new Date(m.timestamp) })),
      }));
    } catch {
      return [];
    }
  }

  private persist(): void {
    localStorage.setItem(STORAGE_KEY, JSON.stringify(this._conversations()));
  }
}
