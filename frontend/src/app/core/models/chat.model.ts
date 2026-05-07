export interface Source {
  content: string;
  title?: string;
  sourceFile?: string;
  chunkIndex?: number;
  pageNumber?: number;
  score?: number;
}

export interface HistoryMessage {
  role: 'user' | 'assistant';
  content: string;
}

export interface ChatRequest {
  question: string;
  tenant: string;
  employeeId?: string;
  history?: HistoryMessage[];
}

export interface ChatResponse {
  question: string;
  answer: string;
  sourcePolicies: Source[];
  policySources: string[];
  scores: number[];
}

export type MessageRole = 'user' | 'assistant';

export interface Message {
  id: string;
  role: MessageRole;
  content: string;
  timestamp: Date;
  sources?: Source[];
  policySources?: string[];
  scores?: number[];
  isLoading?: boolean;
  showEscalation?: boolean;
  escalationSent?: boolean;
}
