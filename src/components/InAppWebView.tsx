import React from 'react';
import { motion } from 'motion/react';
import { ArrowLeft, ExternalLink } from 'lucide-react';
import { getSafeUrl } from '../services/rssEngine';

interface InAppWebViewProps {
  url: string;
  onClose: () => void;
}

export const InAppWebView: React.FC<InAppWebViewProps> = ({ url, onClose }) => {
  const safeUrl = getSafeUrl(url);
  let hostname = safeUrl;
  try {
    hostname = new URL(safeUrl).hostname.replace(/^www\./, '');
  } catch {
    // keep safeUrl
  }

  return (
    <motion.div
      initial={{ opacity: 0, y: 18 }}
      animate={{ opacity: 1, y: 0 }}
      exit={{ opacity: 0, y: 18 }}
      transition={{ duration: 0.22 }}
      className="absolute inset-0 z-50 bg-[#070b14] flex flex-col"
    >
      <div className="px-4 py-3 border-b border-white/10 bg-black/80 backdrop-blur-xl flex items-center justify-between gap-3">
        <button
          type="button"
          onClick={onClose}
          className="p-2 rounded-full bg-white/10 text-gray-200 hover:bg-white/20 transition-colors cursor-pointer"
          aria-label="Close browser"
        >
          <ArrowLeft className="w-4 h-4" />
        </button>

        <div className="min-w-0 flex-1 text-center">
          <p className="text-xs font-semibold text-white truncate">{hostname}</p>
          <p className="text-[10px] text-gray-500 truncate">{safeUrl}</p>
        </div>

        <a
          href={safeUrl}
          target="_blank"
          rel="noopener noreferrer"
          className="p-2 rounded-full bg-indigo-500/20 text-indigo-300 hover:bg-indigo-500/30 transition-colors"
          aria-label="Open external link"
        >
          <ExternalLink className="w-4 h-4" />
        </a>
      </div>

      <div className="relative flex-1 bg-white">
        {safeUrl ? (
          <iframe
            src={safeUrl}
            title={hostname}
            sandbox="allow-same-origin allow-scripts allow-popups allow-forms"
            className="w-full h-full border-0"
          />
        ) : (
          <div className="w-full h-full flex items-center justify-center bg-black text-gray-400 text-sm">
            URL non valido.
          </div>
        )}
      </div>
    </motion.div>
  );
};
