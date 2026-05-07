import { Injectable } from '@angular/core';
import { HttpClient, HttpErrorResponse } from '@angular/common/http';
import { Observable, throwError } from 'rxjs';
import { catchError } from 'rxjs/operators';
import { ChatRequest, ChatResponse, HistoryMessage } from '../models/chat.model';

@Injectable({ providedIn: 'root' })
export class ChatService {
  private readonly apiUrl = 'http://localhost:8080/api';

  constructor(private http: HttpClient) {}

  sendMessage(question: string, history?: HistoryMessage[]): Observable<ChatResponse> {
    const payload: ChatRequest = { question, tenant: 'global', history };
    return this.http.post<ChatResponse>(`${this.apiUrl}/agent/chat`, payload).pipe(
      catchError(this.handleError)
    );
  }

  getPdfUrl(filename: string): string {
    return `${this.apiUrl}/pdfs/${encodeURIComponent(filename)}`;
  }

  private handleError(error: HttpErrorResponse): Observable<never> {
    const message =
      error.status === 0
        ? 'Cannot connect to the server. Is Spring Boot running on port 8080?'
        : `Server error ${error.status}: ${error.statusText}`;
    return throwError(() => new Error(message));
  }
}
