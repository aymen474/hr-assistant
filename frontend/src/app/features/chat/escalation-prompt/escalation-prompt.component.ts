import { Component, Output, EventEmitter } from '@angular/core';
import { CommonModule } from '@angular/common';
import { LucideAngularModule } from 'lucide-angular';

@Component({
  selector: 'app-escalation-prompt',
  standalone: true,
  imports: [CommonModule, LucideAngularModule],
  template: `
    <div class="mt-3 p-4 rounded-xl bg-lhr-card border border-yellow-600/40 shadow-lg">
      <div class="flex items-start gap-3">
        <div class="w-8 h-8 rounded-lg bg-yellow-500/10 border border-yellow-600/30 flex items-center justify-center flex-shrink-0 mt-0.5">
          <lucide-icon name="alert-triangle" class="text-yellow-500" [size]="14" />
        </div>
        <div class="flex-1 min-w-0">
          <p class="text-sm text-lhr-text font-medium mb-1">
            Information not found in policies
          </p>
          <p class="text-xs text-lhr-muted leading-relaxed mb-4">
            I could not confidently find this information in the company policy documents.
            Would you like me to forward your question to HR for a direct response?
          </p>
          <div class="flex items-center gap-2">
            <button
              (click)="confirm.emit()"
              class="inline-flex items-center gap-1.5 px-4 py-2 rounded-lg
                     bg-lhr-primary text-white text-xs font-semibold
                     hover:bg-lhr-primary-dk active:scale-95
                     transition-all duration-150 shadow-md shadow-lhr-primary/30">
              <lucide-icon name="send" [size]="12" />
              Yes, Send to HR
            </button>
            <button
              (click)="cancel.emit()"
              class="inline-flex items-center gap-1.5 px-4 py-2 rounded-lg
                     bg-transparent border border-lhr-border text-lhr-muted text-xs font-medium
                     hover:text-lhr-text hover:border-lhr-muted
                     transition-all duration-150">
              <lucide-icon name="x" [size]="12" />
              Cancel
            </button>
          </div>
        </div>
      </div>
    </div>
  `,
})
export class EscalationPromptComponent {
  @Output() confirm = new EventEmitter<void>();
  @Output() cancel = new EventEmitter<void>();
}
