import React, { useEffect, useMemo, useRef, useState } from 'react';
import { AnimatePresence, motion } from 'motion/react';
import { Check, Copy, Download, Search, Terminal, Trash2, X } from 'lucide-react';
import { ConsoleLogEntry } from '../types';
import { consoleInterceptor } from '../utils/logger';

interface ConsoleLogsModalProps {
  isOpen: boolean;
  onClose: () => void;
}

export function ConsoleLogsModal({ isOpen, onClose }: ConsoleLogsModalProps) {
  const [logs, setLogs] = useState<ConsoleLogEntry[]>([]);
  const [search, setSearch] = useState('');
  const [filter, setFilter] = useState<'all' | 'log' | 'info' | 'warn' | 'error'>('all');
  const [copied, setCopied] = useState(false);
  const scrollRef = useRef<HTMLDivElement>(null);

  useEffect(() => {
    if (isOpen) {
      setLogs([...consoleInterceptor.getLogs()]);
      const unsubscribe = consoleInterceptor.subscribe((newLog) => {
        if (newLog.message === 'Logs cleared') {
          setLogs([]);
        } else {
          setLogs((prev) => [...prev, newLog].slice(-1000));
        }
      });
      return () => unsubscribe();
    }
  }, [isOpen]);

  useEffect(() => {
    if (scrollRef.current) {
      scrollRef.current.scrollTop = scrollRef.current.scrollHeight;
    }
  }, [logs]);

  const filteredLogs = useMemo(() => {
    const q = search.trim().toLowerCase();
    return logs.filter((log) => {
      const matchType = filter === 'all' || log.type === filter;
      const matchSearch =
        !q || log.message.toLowerCase().includes(q) || log.tag.toLowerCase().includes(q);
      return matchType && matchSearch;
    });
  }, [logs, search, filter]);

  const handleCopy = () => {
    const text = filteredLogs
      .map(
        (log) =>
          `[${new Date(log.timestamp).toLocaleTimeString()}] [${log.type.toUpperCase()}] [${log.tag}] ${log.message}`
      )
      .join('\n');
    navigator.clipboard.writeText(text);
    setCopied(true);
    setTimeout(() => setCopied(false), 2000);
  };

  const handleDownload = () => {
    const text = logs
      .map(
        (log) =>
          `[${new Date(log.timestamp).toLocaleTimeString()}] [${log.type.toUpperCase()}] [${log.tag}] ${log.message}`
      )
      .join('\n');
    const blob = new Blob([text], { type: 'text/plain' });
    const url = URL.createObjectURL(blob);
    const a = document.createElement('a');
    a.href = url;
    a.download = `flusso2-logs-${new Date().toISOString().slice(0, 10)}.txt`;
    document.body.appendChild(a);
    a.click();
    document.body.removeChild(a);
    URL.revokeObjectURL(url);
  };

  const getLogColor = (type: ConsoleLogEntry['type']) => {
    switch (type) {
      case 'error':
        return 'text-red-400';
      case 'warn':
        return 'text-yellow-400';
      case 'info':
        return 'text-blue-400';
      default:
        return 'text-gray-300';
    }
  };

  return (
    <AnimatePresence>
      {isOpen && (
        <div
          key="console-logs-dialog"
          className="fixed inset-0 z-[100] flex items-center justify-center p-3 sm:p-6 bg-black/75 backdrop-blur-md"
        >
          <motion.div
            initial={{ scale: 0.95, opacity: 0, y: 15 }}
            animate={{ scale: 1, opacity: 1, y: 0 }}
            exit={{ scale: 0.95, opacity: 0, y: 15 }}
            className="w-full max-w-2xl h-[85vh] bg-gray-950 border border-gray-800 rounded-3xl flex flex-col overflow-hidden shadow-2xl"
          >
            {/* Header */}
            <div className="p-4 sm:p-5 border-b border-gray-800 flex items-center justify-between bg-gray-950/90 backdrop-blur-xl shrink-0">
              <div className="flex items-center gap-3">
                <div className="p-2.5 bg-indigo-500/20 rounded-xl">
                  <Terminal className="w-5 h-5 text-indigo-400" />
                </div>
                <div>
                  <h2 className="text-lg font-bold text-white leading-none">Console Logs</h2>
                  <p className="text-[10px] text-gray-500 uppercase tracking-widest mt-1">
                    System Debug Output
                  </p>
                </div>
              </div>
              <button
                onClick={onClose}
                className="p-2 bg-gray-900 rounded-full hover:bg-gray-800 text-gray-400 hover:text-white transition-colors cursor-pointer"
                aria-label="Close"
              >
                <X className="w-5 h-5" />
              </button>
            </div>

            {/* Toolbar */}
            <div className="p-3.5 border-b border-gray-800 flex flex-col gap-3 bg-gray-900/30 shrink-0">
              <div className="relative">
                <Search className="absolute left-3 top-1/2 -translate-y-1/2 w-4 h-4 text-gray-500" />
                <input
                  type="text"
                  placeholder="Search logs..."
                  value={search}
                  onChange={(e) => setSearch(e.target.value)}
                  className="w-full pl-9 pr-4 py-2 bg-gray-900 border border-gray-800 rounded-xl text-xs text-white focus:outline-none focus:ring-2 focus:ring-indigo-500/50"
                />
              </div>

              <div className="flex items-center justify-between gap-2">
                <div className="flex gap-1 overflow-x-auto">
                  {(['all', 'log', 'info', 'warn', 'error'] as const).map((t) => (
                    <button
                      key={t}
                      onClick={() => setFilter(t)}
                      className={`px-2.5 py-1 rounded-lg text-[10px] font-bold uppercase tracking-wider transition-all border cursor-pointer ${
                        filter === t
                          ? 'bg-indigo-600 text-white border-indigo-500 shadow-md shadow-indigo-500/20'
                          : 'bg-gray-900 text-gray-500 border-gray-800 hover:text-gray-300'
                      }`}
                    >
                      {t}
                    </button>
                  ))}
                </div>

                <div className="flex gap-1.5 shrink-0">
                  <button
                    onClick={handleCopy}
                    className="p-2 bg-gray-900 rounded-lg hover:bg-gray-800 text-gray-400 hover:text-white transition-colors border border-gray-800 cursor-pointer"
                    title="Copy logs"
                  >
                    {copied ? <Check className="w-4 h-4 text-green-400" /> : <Copy className="w-4 h-4" />}
                  </button>
                  <button
                    onClick={handleDownload}
                    className="p-2 bg-gray-900 rounded-lg hover:bg-gray-800 text-gray-400 hover:text-white transition-colors border border-gray-800 cursor-pointer"
                    title="Download logs"
                  >
                    <Download className="w-4 h-4" />
                  </button>
                  <button
                    onClick={() => consoleInterceptor.clearLogs()}
                    className="p-2 bg-red-950/20 rounded-lg hover:bg-red-950/40 text-red-400 hover:text-red-300 transition-colors border border-red-900/20 cursor-pointer"
                    title="Clear logs"
                  >
                    <Trash2 className="w-4 h-4" />
                  </button>
                </div>
              </div>
            </div>

            {/* Logs List */}
            <div
              ref={scrollRef}
              className="flex-1 overflow-y-auto p-4 font-mono text-[11px] leading-relaxed selection:bg-indigo-500/30"
            >
              {filteredLogs.length === 0 ? (
                <div className="h-full flex flex-col items-center justify-center opacity-30 text-center">
                  <Terminal className="w-10 h-10 mb-2" />
                  <p className="text-xs uppercase tracking-widest font-bold">No logs found</p>
                </div>
              ) : (
                <div className="space-y-1.5">
                  {filteredLogs.map((log, index) => (
                    <div key={index} className="flex gap-2.5 border-b border-gray-900/60 pb-1">
                      <span className="text-gray-600 shrink-0 select-none">
                        {new Date(log.timestamp).toLocaleTimeString()}
                      </span>
                      <span
                        className={`font-bold shrink-0 w-12 text-center select-none uppercase ${getLogColor(
                          log.type
                        )}`}
                      >
                        [{log.type}]
                      </span>
                      <pre
                        className={`whitespace-pre-wrap break-all flex-1 m-0 font-mono ${getLogColor(
                          log.type
                        )}`}
                      >
                        [{log.tag}] {log.message}
                      </pre>
                    </div>
                  ))}
                </div>
              )}
            </div>

            {/* Footer */}
            <div className="p-3 bg-gray-950 border-t border-gray-800 text-center text-[10px] text-gray-600 uppercase tracking-widest font-semibold">
              Showing {filteredLogs.length} of {logs.length} entries
            </div>
          </motion.div>
        </div>
      )}
    </AnimatePresence>
  );
}
