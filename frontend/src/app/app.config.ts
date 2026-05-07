import { ApplicationConfig } from '@angular/core';
import { provideRouter } from '@angular/router';
import { provideHttpClient } from '@angular/common/http';
import {
  LUCIDE_ICONS,
  LucideIconProvider,
  Sparkles,
  Plus,
  Search,
  Clock,
  MessageSquare,
  Settings,
  HelpCircle,
  Bell,
  ArrowUp,
  Paperclip,
  FileText,
  CheckCircle,
  X,
  AlertTriangle,
  Send,
} from 'lucide-angular';

import { routes } from './app.routes';

export const appConfig: ApplicationConfig = {
  providers: [
    provideRouter(routes),
    provideHttpClient(),
    {
      provide: LUCIDE_ICONS,
      multi: true,
      useValue: new LucideIconProvider({
        Sparkles,
        Plus,
        Search,
        Clock,
        MessageSquare,
        Settings,
        HelpCircle,
        Bell,
        ArrowUp,
        Paperclip,
        FileText,
        CheckCircle,
        X,
        AlertTriangle,
        Send,
      }),
    },
  ],
};
