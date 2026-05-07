import { Component, Input, Output, EventEmitter, computed } from '@angular/core';
import { CommonModule } from '@angular/common';
import { LucideAngularModule } from 'lucide-angular';
import { NgxExtendedPdfViewerModule } from 'ngx-extended-pdf-viewer';
import { PdfSource } from '../chat/chat.component';

@Component({
  selector: 'app-pdf-viewer-modal',
  standalone: true,
  imports: [CommonModule, LucideAngularModule, NgxExtendedPdfViewerModule],
  template: `
    <!-- Backdrop -->
    <div
      class="fixed inset-0 bg-black/70 backdrop-blur-sm z-50 flex items-center justify-center p-4"
      (click)="close.emit()">

      <!-- Modal -->
      <div
        class="bg-lhr-sidebar rounded-2xl w-full max-w-5xl flex flex-col
               border border-lhr-border shadow-2xl"
        style="height: 88vh"
        (click)="$event.stopPropagation()">

        <!-- Modal header -->
        <div class="flex items-center justify-between px-5 py-3.5 border-b border-lhr-border flex-shrink-0">
          <div class="flex items-center gap-2.5 min-w-0">
            <lucide-icon name="file-text" class="text-lhr-primary flex-shrink-0" [size]="18" />
            <span class="text-sm font-semibold text-lhr-text truncate max-w-md">
              {{ source.filename }}
            </span>
            @if (source.pageNumber && source.pageNumber > 0) {
              <span class="text-xs text-lhr-muted flex-shrink-0 bg-lhr-card px-2 py-0.5 rounded border border-lhr-border">
                Page {{ source.pageNumber }}
              </span>
            }
          </div>
          <button
            (click)="close.emit()"
            class="text-lhr-muted hover:text-lhr-text hover:bg-lhr-card
                   w-8 h-8 rounded-lg flex items-center justify-center
                   transition-all duration-150 flex-shrink-0 ml-4">
            <lucide-icon name="x" [size]="18" />
          </button>
        </div>

        <!-- PDF Viewer -->
        <div class="flex-1 overflow-hidden rounded-b-2xl">
          <ngx-extended-pdf-viewer
            [src]="pdfUrl()"
            [page]="source.pageNumber && source.pageNumber > 0 ? source.pageNumber : 1"
            [showToolbar]="false"
            [textLayer]="true"
            [zoom]="'page-width'"
            backgroundColor="#1c2333"
            height="100%">
          </ngx-extended-pdf-viewer>
        </div>
      </div>
    </div>
  `,
})
export class PdfViewerModalComponent {
  @Input({ required: true }) source!: PdfSource;
  @Output() close = new EventEmitter<void>();

  readonly pdfUrl = computed(
    () => `http://localhost:8080/api/pdfs/${encodeURIComponent(this.source.filename)}`
  );
}
