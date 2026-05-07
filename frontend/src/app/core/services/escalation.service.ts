import { Injectable } from '@angular/core';
import { HttpClient } from '@angular/common/http';
import { Observable } from 'rxjs';

interface EscalationRequest {
  question: string;
  userEmail?: string;
}

interface EscalationResponse {
  status: string;
  message: string;
}

const LOW_CONFIDENCE_PHRASES = [
  'could not find',
  "don't have information",
  "i don't have",
  'not found in policies',
  'unable to find',
  'does not contain',
  'not present in',
  'no information',
  'cannot find',
  'not available in',
  'outside the scope',
  'no relevant',
  'not indexed',
  'could not locate',
  'i am sorry',
  'i was unable',
  'not specified in',
  'not mentioned in',
  'not included in',
  'do not have access',
  'not in the document',
  'not contain information',
];

@Injectable({ providedIn: 'root' })
export class EscalationService {
  private readonly apiUrl = 'http://localhost:8080/api';

  constructor(private http: HttpClient) {}

  isLowConfidence(answerText: string): boolean {
    const lower = answerText.toLowerCase();
    return LOW_CONFIDENCE_PHRASES.some((phrase) => lower.includes(phrase));
  }

  escalate(question: string, userEmail?: string): Observable<EscalationResponse> {
    const payload: EscalationRequest = { question, userEmail };
    return this.http.post<EscalationResponse>(`${this.apiUrl}/escalate`, payload);
  }
}
