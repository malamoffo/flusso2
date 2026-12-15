import { ConsoleLogEntry } from '../types';

type Listener = (entry: ConsoleLogEntry) => void;

class ConsoleInterceptor {
  private logs: ConsoleLogEntry[] = [];
  private listeners: Set<Listener> = new Set();
  private maxLogs = 1000;

  constructor() {
    this.interceptConsole();
  }

  private interceptConsole() {
    const originalLog = console.log;
    const originalInfo = console.info;
    const originalWarn = console.warn;
    const originalError = console.error;

    console.log = (...args: any[]) => {
      this.addLog('log', args);
      originalLog.apply(console, args);
    };

    console.info = (...args: any[]) => {
      this.addLog('info', args);
      originalInfo.apply(console, args);
    };

    console.warn = (...args: any[]) => {
      this.addLog('warn', args);
      originalWarn.apply(console, args);
    };

    console.error = (...args: any[]) => {
      this.addLog('error', args);
      originalError.apply(console, args);
    };
  }

  private formatArgs(args: any[]): { tag: string; message: string } {
    if (args.length === 0) return { tag: 'App', message: '' };
    let tag = 'App';
    let message = '';

    if (typeof args[0] === 'string' && /^\[.+\]$/.test(args[0])) {
      tag = args[0].slice(1, -1);
      message = args.slice(1).map((a) => (typeof a === 'object' ? JSON.stringify(a) : String(a))).join(' ');
    } else {
      message = args.map((a) => (typeof a === 'object' ? JSON.stringify(a) : String(a))).join(' ');
    }

    return { tag, message };
  }

  private addLog(type: ConsoleLogEntry['type'], args: any[]) {
    const { tag, message } = this.formatArgs(args);
    const entry: ConsoleLogEntry = {
      timestamp: Date.now(),
      type,
      tag,
      message,
    };
    this.logs.push(entry);
    if (this.logs.length > this.maxLogs) {
      this.logs.shift();
    }
    this.listeners.forEach((listener) => listener(entry));
  }

  getLogs(): ConsoleLogEntry[] {
    return [...this.logs];
  }

  clearLogs() {
    this.logs = [];
    this.listeners.forEach((listener) =>
      listener({ timestamp: Date.now(), type: 'info', tag: 'System', message: 'Logs cleared' })
    );
  }

  subscribe(listener: Listener): () => void {
    this.listeners.add(listener);
    return () => {
      this.listeners.delete(listener);
    };
  }
}

export const consoleInterceptor = new ConsoleInterceptor();
