import { Component, OnInit } from '@angular/core';
import { CommonModule } from '@angular/common';
import { SidebarComponent } from './features/sidebar/sidebar.component';
import { ChatComponent } from './features/chat/chat.component';
import { ConversationService } from './core/services/conversation.service';

@Component({
  selector: 'app-root',
  standalone: true,
  imports: [CommonModule, SidebarComponent, ChatComponent],
  template: `
    <div class="flex h-screen overflow-hidden bg-lhr-bg">
      <app-sidebar class="flex-shrink-0" />
      <main class="flex-1 flex flex-col min-w-0 min-h-0 overflow-hidden">
        <app-chat class="flex flex-col flex-1 min-h-0" />
      </main>
    </div>
  `,
})
export class AppComponent implements OnInit {
  constructor(private convService: ConversationService) {}

  ngOnInit(): void {
    if (this.convService.conversations().length === 0) {
      this.convService.startNew();
    } else {
      this.convService.setActive(this.convService.conversations()[0].id);
    }
  }
}
