import { Component, Input, Output, EventEmitter, computed } from '@angular/core';
import { CommonModule } from '@angular/common';
import { LucideAngularModule } from 'lucide-angular';
import { Message } from '../../../core/models/chat.model';
import { SourceChipComponent, SourceChipData } from '../source-chip/source-chip.component';
import { EscalationPromptComponent } from '../escalation-prompt/escalation-prompt.component';
import { PdfSource } from '../chat.component';

@Component({
  selector: 'app-message',
  standalone: true,
  imports: [
    CommonModule,
    LucideAngularModule,
    SourceChipComponent,
    EscalationPromptComponent,
  ],
  template: `
    @if (message.role === 'user') {
      <!-- User message -->
      <div class="flex justify-end mb-4 animate-fade-in">
        <div class="max-w-[70%] bg-lhr-user-bubble text-white rounded-2xl rounded-tr-sm
                    px-4 py-3 text-sm leading-relaxed shadow-lg shadow-lhr-user-bubble/20">
          {{ message.content }}
        </div>
      </div>
    } @else {
      <!-- Assistant message -->
      <div class="flex gap-3 mb-5 animate-fade-in">
        <!-- Avatar -->
        <div class="w-8 h-8 rounded-full bg-gradient-to-br from-purple-600 to-lhr-primary
                    flex-shrink-0 flex items-center justify-center mt-0.5 shadow-md">
          <lucide-icon name="sparkles" class="text-white" [size]="14" />
        </div>

        <div class="flex-1 min-w-0">
          @if (message.isLoading) {
            <!-- Loading dots -->
            <div class="bg-lhr-card border border-lhr-border rounded-2xl rounded-tl-sm px-4 py-4
                        inline-flex items-center gap-1.5">
              <span class="typing-dot"></span>
              <span class="typing-dot"></span>
              <span class="typing-dot"></span>
            </div>
          } @else {
            <!-- Answer bubble -->
            <div class="bg-lhr-card border border-lhr-border rounded-2xl rounded-tl-sm
                        px-4 py-3.5 text-sm text-lhr-text leading-relaxed whitespace-pre-wrap">
              {{ message.content }}
            </div>

            <!-- Source chips -->
            @if (sourcesWithScores().length > 0) {
              <div class="flex flex-wrap gap-2 mt-2.5">
                @for (src of sourcesWithScores(); track src.filename) {
                  <app-source-chip [source]="src" (click)="openPdf.emit(src)" />
                }
              </div>
            }

            <!-- Escalation prompt -->
            @if (message.showEscalation && !message.escalationSent) {
              <app-escalation-prompt
                (confirm)="escalate.emit(message.id)"
                (cancel)="cancelEscalation.emit(message.id)" />
            }

            <!-- Escalation sent confirmation -->
            @if (message.escalationSent) {
              <div class="mt-3 inline-flex items-center gap-1.5 text-xs text-lhr-teal
                          bg-lhr-teal/10 border border-lhr-teal/30 rounded-lg px-3 py-2">
                <lucide-icon name="check-circle" [size]="13" />
                Your question has been forwarded to HR.
              </div>
            }
          }
        </div>
      </div>
    }
  `,
})
export class MessageComponent {
  @Input({ required: true }) message!: Message;
  @Output() openPdf = new EventEmitter<PdfSource>();
  @Output() escalate = new EventEmitter<string>();
  @Output() cancelEscalation = new EventEmitter<string>();

  readonly sourcesWithScores = computed((): SourceChipData[] => {
    const filenames = this.message.policySources ?? [];
    const scores = this.message.scores ?? [];
    const sources = this.message.sources ?? [];

    return filenames.map((filename, i) => ({
      filename,
      score: scores[i] ?? 0,
      pageNumber: sources[i]?.pageNumber,
      highlightText: sources[i]?.content?.slice(0, 80),
    }));
  });
}
