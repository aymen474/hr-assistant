import { Component, Input } from '@angular/core';
import { CommonModule } from '@angular/common';
import { LucideAngularModule } from 'lucide-angular';

export interface SourceChipData {
  filename: string;
  score: number;
  pageNumber?: number;
  highlightText?: string;
}

@Component({
  selector: 'app-source-chip',
  standalone: true,
  imports: [CommonModule, LucideAngularModule],
  template: `
    <button
      class="inline-flex items-center gap-1.5 px-3 py-1.5 rounded-full
             bg-lhr-card border border-lhr-border text-xs text-lhr-muted
             hover:border-lhr-primary hover:text-lhr-text hover:bg-lhr-primary/5
             transition-all duration-150 group cursor-pointer max-w-[220px]">
      <lucide-icon name="file-text" class="text-lhr-primary flex-shrink-0" [size]="12" />
      <span class="truncate font-medium">{{ displayName }}</span>
      @if (source.pageNumber) {
        <span class="text-lhr-muted/70 flex-shrink-0">p.{{ source.pageNumber }}</span>
      }
      <span class="text-lhr-teal font-semibold flex-shrink-0">{{ scorePercent }}%</span>
    </button>
  `,
})
export class SourceChipComponent {
  @Input({ required: true }) source!: SourceChipData;

  get displayName(): string {
    const name = this.source.filename ?? '';
    return name.endsWith('.pdf') ? name.slice(0, -4) : name;
  }

  get scorePercent(): number {
    return Math.round((this.source.score ?? 0) * 100);
  }
}
