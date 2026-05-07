import {
  Component,
  computed,
  signal,
  ViewChild,
  ElementRef,
  AfterViewChecked,
} from '@angular/core';
import { CommonModule } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { LucideAngularModule } from 'lucide-angular';
import { ChatService } from '../../core/services/chat.service';
import { ConversationService } from '../../core/services/conversation.service';
import { EscalationService } from '../../core/services/escalation.service';
import { HistoryMessage, Message, Source } from '../../core/models/chat.model';
import { MessageComponent } from './message/message.component';
import { PdfViewerModalComponent } from '../pdf-viewer/pdf-viewer-modal.component';

export interface PdfSource {
  filename: string;
  pageNumber?: number;
  highlightText?: string;
}

@Component({
  selector: 'app-chat',
  standalone: true,
  imports: [
    CommonModule,
    FormsModule,
    LucideAngularModule,
    MessageComponent,
    PdfViewerModalComponent,
  ],
  template: `
    <div class="flex flex-col h-full min-h-0 bg-lhr-bg">

      <!-- Header -->
      <header class="flex items-center justify-between px-6 py-3.5 border-b border-lhr-border bg-lhr-sidebar flex-shrink-0">
        <div class="flex items-center gap-3">
          <span class="font-semibold text-lhr-text">HR Assistant</span>
          <span class="text-[10px] px-2 py-0.5 rounded-md bg-lhr-primary/10 text-lhr-primary
                       border border-lhr-primary/30 font-semibold tracking-wide uppercase">BETA</span>
        </div>
        <div class="flex items-center gap-4">
          <lucide-icon name="bell" class="text-lhr-muted hover:text-lhr-text cursor-pointer transition-colors" [size]="18" />
          <lucide-icon name="settings" class="text-lhr-muted hover:text-lhr-text cursor-pointer transition-colors" [size]="18" />
          <div class="w-8 h-8 rounded-full bg-gradient-to-br from-lhr-primary to-purple-600
                      flex items-center justify-center text-white text-xs font-bold cursor-pointer">
            U
          </div>
        </div>
      </header>

      <!-- Message area -->
      <div class="flex-1 overflow-y-auto" #scrollContainer>
        @if (messages().length === 0) {
          <!-- Empty state -->
          <div class="flex flex-col items-center justify-center h-full text-center px-6 py-12">
            <div class="w-20 h-20 rounded-3xl bg-gradient-to-br from-purple-600 via-indigo-500 to-lhr-primary
                        flex items-center justify-center mb-6 shadow-2xl shadow-lhr-primary/30 relative">
              <lucide-icon name="sparkles" class="text-white" [size]="36" />
              <div class="absolute -bottom-1 -right-1 w-5 h-5 rounded-full bg-lhr-teal border-2 border-lhr-bg"></div>
            </div>
            <h2 class="text-3xl font-bold text-lhr-text mb-3">How can I help you today?</h2>
            <p class="text-lhr-muted text-sm max-w-md leading-relaxed">
              Ask me about policies, employee data, benefits, or any<br />HR-related task.
            </p>
          </div>
        } @else {
          <div class="p-6 space-y-2 max-w-4xl mx-auto w-full">
            @for (msg of messages(); track msg.id) {
              <app-message
                [message]="msg"
                (openPdf)="onOpenPdf($event)"
                (escalate)="onEscalate($event)"
                (cancelEscalation)="onCancelEscalation($event)" />
            }
          </div>
        }
      </div>

      <!-- Input bar -->
      <div class="px-6 pb-5 pt-3 flex-shrink-0 max-w-4xl mx-auto w-full">
        <form
          (ngSubmit)="onSend()"
          class="flex items-center gap-3 bg-lhr-card border border-lhr-border
                 rounded-2xl px-4 py-3 focus-within:border-lhr-primary/50 transition-colors duration-200">
          <lucide-icon name="paperclip" class="text-lhr-muted flex-shrink-0" [size]="18" />
          <input
            #inputEl
            [(ngModel)]="inputText"
            name="message"
            placeholder="Message Lumina HR Assistant..."
            [disabled]="isLoading()"
            (keydown.enter)="onEnter($any($event))"
            class="flex-1 bg-transparent text-sm text-lhr-text placeholder-lhr-muted
                   focus:outline-none disabled:opacity-50 resize-none leading-relaxed" />
          <button
            type="submit"
            [disabled]="!inputText.trim() || isLoading()"
            class="w-9 h-9 rounded-full bg-lhr-primary flex items-center justify-center flex-shrink-0
                   hover:bg-lhr-primary-dk disabled:opacity-40 disabled:cursor-not-allowed
                   transition-all duration-150 active:scale-95 shadow-lg shadow-lhr-primary/30">
            <lucide-icon name="arrow-up" class="text-white" [size]="16" />
          </button>
        </form>
        <p class="text-center text-[11px] text-lhr-muted mt-2 opacity-60">
          Lumina HR may make mistakes. Verify important information with HR.
        </p>
      </div>
    </div>

    <!-- PDF Viewer Modal -->
    @if (pdfSource()) {
      <app-pdf-viewer-modal
        [source]="pdfSource()!"
        (close)="pdfSource.set(null)" />
    }
  `,
})
export class ChatComponent implements AfterViewChecked {
  @ViewChild('scrollContainer') private scrollContainer!: ElementRef<HTMLDivElement>;

  inputText = '';
  isLoading = signal(false);
  pdfSource = signal<PdfSource | null>(null);
  private shouldScroll = false;

  constructor(
    private chatService: ChatService,
    private convService: ConversationService,
    private escalationService: EscalationService
  ) {}

  readonly messages = computed(() => this.convService.activeConversation()?.messages ?? []);

  ngAfterViewChecked(): void {
    if (this.shouldScroll) {
      this.scrollToBottom();
      this.shouldScroll = false;
    }
  }

  onEnter(event: KeyboardEvent): void {
    if (!event.shiftKey) {
      event.preventDefault();
      this.onSend();
    }
  }

  onSend(): void {
    const text = this.inputText.trim();
    if (!text || this.isLoading()) return;

    this.inputText = '';
    this.isLoading.set(true);

    const userMsg: Message = {
      id: crypto.randomUUID(),
      role: 'user',
      content: text,
      timestamp: new Date(),
    };
    this.convService.addMessage(userMsg);

    const loadingId = crypto.randomUUID();
    const loadingMsg: Message = {
      id: loadingId,
      role: 'assistant',
      content: '',
      timestamp: new Date(),
      isLoading: true,
    };
    this.convService.addMessage(loadingMsg);
    this.shouldScroll = true;

    // Collect last 5 completed messages as context (exclude loading placeholders)
    const history: HistoryMessage[] = (this.convService.activeConversation()?.messages ?? [])
      .filter(m => !m.isLoading && m.content.trim().length > 0)
      .slice(-5)
      .map(m => ({ role: m.role, content: m.content }));

    this.chatService.sendMessage(text, history).subscribe({
      next: (res) => {
        const showEscalation = this.escalationService.isLowConfidence(res.answer);
        // Don't show sources when the agent couldn't find the answer in the policies
        const hasSources = !showEscalation;
        this.convService.updateMessage(loadingId, {
          content: res.answer,
          sources:       hasSources ? (res.sourcePolicies ?? []) : [],
          policySources: hasSources ? (res.policySources ?? []) : [],
          scores:        hasSources ? (res.scores ?? []) : [],
          isLoading: false,
          showEscalation,
        });
        this.isLoading.set(false);
        this.shouldScroll = true;
      },
      error: (err: Error) => {
        this.convService.updateMessage(loadingId, {
          content: `Sorry, I encountered an error: ${err.message}`,
          isLoading: false,
        });
        this.isLoading.set(false);
        this.shouldScroll = true;
      },
    });
  }

  onOpenPdf(source: PdfSource): void {
    this.pdfSource.set(source);
  }

  onEscalate(messageId: string): void {
    const msg = this.convService.activeConversation()?.messages.find((m) => m.id === messageId);
    if (!msg) return;

    this.escalationService.escalate(msg.content).subscribe({
      next: () => {
        this.convService.updateMessage(messageId, {
          showEscalation: false,
          escalationSent: true,
        });
      },
      error: () => {
        this.convService.updateMessage(messageId, {
          showEscalation: false,
          escalationSent: false,
        });
      },
    });
  }

  onCancelEscalation(messageId: string): void {
    this.convService.updateMessage(messageId, { showEscalation: false });
  }

  private scrollToBottom(): void {
    try {
      const el = this.scrollContainer.nativeElement;
      el.scrollTop = el.scrollHeight;
    } catch {}
  }
}
