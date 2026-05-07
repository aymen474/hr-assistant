import { Component, computed } from '@angular/core';
import { CommonModule } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { LucideAngularModule } from 'lucide-angular';
import { ConversationService } from '../../core/services/conversation.service';

@Component({
  selector: 'app-sidebar',
  standalone: true,
  imports: [CommonModule, FormsModule, LucideAngularModule],
  template: `
    <aside class="w-64 h-screen flex flex-col bg-lhr-sidebar border-r border-lhr-border">

      <!-- Brand -->
      <div class="px-5 py-4 border-b border-lhr-border">
        <div class="flex items-center gap-2.5">
          <div class="w-8 h-8 rounded-lg bg-gradient-to-br from-purple-600 to-lhr-primary flex items-center justify-center flex-shrink-0">
            <lucide-icon name="sparkles" class="text-white" [size]="16" />
          </div>
          <span class="font-bold text-lhr-text text-lg leading-tight">Lumina HR</span>
        </div>
        <p class="text-xs text-lhr-muted mt-1.5 ml-10">Intelligence in Focus</p>
      </div>

      <!-- New Chat -->
      <div class="px-3 pt-3 pb-2">
        <button
          (click)="onNewChat()"
          class="w-full flex items-center justify-center gap-2 py-2.5 px-4
                 bg-gradient-to-r from-lhr-primary to-lhr-primary-dk
                 rounded-xl text-white font-medium text-sm
                 hover:opacity-90 active:scale-95 transition-all duration-150 shadow-lg shadow-lhr-primary/20">
          <lucide-icon name="plus" [size]="16" />
          New Chat
        </button>
      </div>

      <!-- Search -->
      <div class="px-3 pb-3">
        <div class="relative">
          <lucide-icon
            name="search"
            class="absolute left-3 top-1/2 -translate-y-1/2 text-lhr-muted pointer-events-none"
            [size]="13" />
          <input
            [(ngModel)]="searchQuery"
            type="text"
            placeholder="Search recent chats"
            class="w-full bg-lhr-card border border-lhr-border rounded-lg pl-8 pr-3 py-2
                   text-xs text-lhr-text placeholder-lhr-muted
                   focus:outline-none focus:border-lhr-primary transition-colors duration-150" />
        </div>
      </div>

      <!-- History nav -->
      <div class="px-3 pb-3">
        <div class="flex items-center gap-2 px-3 py-2 rounded-lg cursor-pointer group">
          <lucide-icon name="clock" class="text-lhr-teal" [size]="15" />
          <span class="text-sm font-medium text-lhr-teal">History</span>
          <div class="h-0.5 flex-1 bg-lhr-teal/60 rounded-full mt-0.5"></div>
        </div>
      </div>

      <!-- Recent conversations -->
      <div class="flex-1 overflow-y-auto px-3 space-y-0.5">
        @if (filteredConversations().length > 0) {
          <p class="text-[10px] text-lhr-muted uppercase tracking-widest mb-2 px-3 font-medium">Recent</p>
          @for (conv of filteredConversations(); track conv.id) {
            <button
              (click)="onSelect(conv.id)"
              class="w-full flex items-center gap-2.5 px-3 py-2.5 rounded-lg cursor-pointer text-left text-sm transition-all duration-150"
              [class.bg-lhr-card]="activeId() === conv.id"
              [class.text-lhr-text]="activeId() === conv.id"
              [class.border]="activeId() === conv.id"
              [class.border-lhr-border]="activeId() === conv.id"
              [class.text-lhr-muted]="activeId() !== conv.id"
              [class.hover:bg-lhr-card]="activeId() !== conv.id"
              [class.hover:text-lhr-text]="activeId() !== conv.id">
              <lucide-icon name="message-square" [size]="14" class="flex-shrink-0 opacity-70" />
              <span class="truncate">{{ conv.title }}</span>
            </button>
          }
        } @else {
          <div class="px-3 py-4 text-center text-lhr-muted text-xs">No conversations yet</div>
        }
      </div>

      <!-- Bottom nav -->
      <div class="p-3 border-t border-lhr-border space-y-0.5">
        <button class="flex items-center gap-2.5 w-full px-3 py-2.5 rounded-lg
                       text-lhr-muted hover:text-lhr-text hover:bg-lhr-card
                       text-sm transition-all duration-150">
          <lucide-icon name="settings" [size]="15" />
          Settings
        </button>
        <button class="flex items-center gap-2.5 w-full px-3 py-2.5 rounded-lg
                       text-lhr-muted hover:text-lhr-text hover:bg-lhr-card
                       text-sm transition-all duration-150">
          <lucide-icon name="help-circle" [size]="15" />
          Help Center
        </button>
      </div>
    </aside>
  `,
})
export class SidebarComponent {
  searchQuery = '';

  constructor(private convService: ConversationService) {}

  readonly activeId = this.convService.activeId;
  readonly conversations = this.convService.conversations;

  readonly filteredConversations = computed(() => {
    const q = this.searchQuery.toLowerCase();
    if (!q) return this.conversations();
    return this.conversations().filter((c) => c.title.toLowerCase().includes(q));
  });

  onNewChat(): void {
    this.convService.startNew();
  }

  onSelect(id: string): void {
    this.convService.setActive(id);
  }
}
