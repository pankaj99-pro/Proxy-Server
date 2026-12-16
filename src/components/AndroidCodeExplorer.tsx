import React, { useMemo, useState } from 'react';
import { Check, Copy, Download, FileCode2, Search, Terminal } from 'lucide-react';
import type { AndroidFileEntry } from '../types/vpn';

interface AndroidCodeExplorerProps {
  files: AndroidFileEntry[];
  loading: boolean;
}

type FileFilterCategory = 'all' | 'java-jni' | 'kotlin' | 'gradle-manifest' | 'server-script';

export const AndroidCodeExplorer: React.FC<AndroidCodeExplorerProps> = ({ files, loading }) => {
  const [category, setCategory] = useState<FileFilterCategory>('all');
  const [search, setSearch] = useState('');
  const [selectedPath, setSelectedPath] = useState<string>('');
  const [copied, setCopied] = useState(false);

  const filteredFiles = useMemo(() => {
    return files.filter((file) => {
      const p = file.path.toLowerCase();
      const matchesCat =
        category === 'all' ||
        (category === 'java-jni' && (p.endsWith('.java') || p.endsWith('.c') || p.endsWith('cmakelists.txt'))) ||
        (category === 'kotlin' && p.endsWith('.kt')) ||
        (category === 'gradle-manifest' && (p.endsWith('.kts') || p.endsWith('.xml') || p.endsWith('.properties') || p.endsWith('.pro'))) ||
        (category === 'server-script' && p.endsWith('.sh'));

      const q = search.trim().toLowerCase();
      const matchesQuery = !q || p.includes(q) || file.content.toLowerCase().includes(q);
      return matchesCat && matchesQuery;
    });
  }, [files, category, search]);

  const activeFile = useMemo(() => {
    if (filteredFiles.length === 0) return null;
    return filteredFiles.find((f) => f.path === selectedPath) ?? filteredFiles[0];
  }, [filteredFiles, selectedPath]);

  const handleCopy = async () => {
    if (!activeFile) return;
    await navigator.clipboard.writeText(activeFile.content);
    setCopied(true);
    window.setTimeout(() => setCopied(false), 1800);
  };

  const categories: Array<{ id: FileFilterCategory; label: string }> = [
    { id: 'all', label: 'All Deliverables' },
    { id: 'java-jni', label: 'Java & C JNI' },
    { id: 'kotlin', label: 'Kotlin & Compose' },
    { id: 'gradle-manifest', label: 'Gradle & Manifest' },
    { id: 'server-script', label: 'Ubuntu BBR Script' },
  ];

  return (
    <section
      aria-label="Android Production Codebase Explorer"
      className="flex h-full min-h-[680px] flex-col overflow-hidden rounded-2xl border border-[#1E2E3F] bg-[#0B141E]"
    >
      {/* Explorer Header */}
      <div className="flex flex-wrap items-center justify-between gap-3 border-b border-[#1E2E3F] bg-[#0E1824] px-5 py-3.5">
        <div>
          <h2 className="text-base font-bold text-slate-100">
            Android WireGuard &amp; BBR Production Source
          </h2>
          <p className="text-xs text-slate-400">
            {files.length} complete un-truncated project files · Kotlin + Java VpnService + C JNI + Ubuntu 24.04 Bash
          </p>
        </div>
        <div className="flex flex-wrap items-center gap-2">
          <div className="relative">
            <Search className="pointer-events-none absolute left-3 top-1/2 h-3.5 w-3.5 -translate-y-1/2 text-slate-400" />
            <input
              type="text"
              value={search}
              onChange={(e) => setSearch(e.target.value)}
              placeholder="Filter files or symbols..."
              className="w-52 rounded-lg border border-[#223344] bg-[#081018] py-1.5 pl-8 pr-3 text-xs text-slate-100 placeholder:text-slate-500 focus:border-[#2CC8F2] focus:outline-none"
            />
          </div>
          <a
            href="/api/android-project.tar.gz"
            download="turbovpn-pro-android.tar.gz"
            className="flex items-center gap-1.5 rounded-lg bg-[#18384A] px-3 py-1.5 text-xs font-semibold text-[#2CC8F2] hover:bg-[#1E465C] whitespace-nowrap"
          >
            <Download className="h-3.5 w-3.5" />
            <span>Download Project (.tar.gz)</span>
          </a>
        </div>
      </div>

      {/* Category Filter Segmented Control */}
      <div className="flex flex-wrap items-center gap-1.5 border-b border-[#1E2E3F] bg-[#0A131C] px-4 py-2.5">
        {categories.map((cat) => (
          <button
            key={cat.id}
            type="button"
            onClick={() => setCategory(cat.id)}
            className={`whitespace-nowrap rounded-lg px-3 py-1.5 text-xs font-medium transition-colors ${
              category === cat.id
                ? 'bg-[#173143] text-[#2CC8F2]'
                : 'text-slate-400 hover:bg-white/5 hover:text-slate-200'
            }`}
          >
            {cat.label}
          </button>
        ))}
      </div>

      {/* Split File Tree + Code View */}
      <div className="grid flex-1 grid-cols-1 lg:grid-cols-[270px_1fr] overflow-hidden">
        {/* File List Sidebar */}
        <div className="max-h-64 overflow-y-auto border-b border-[#1E2E3F] bg-[#091119] p-2.5 lg:max-h-[700px] lg:border-b-0 lg:border-r">
          {loading ? (
            <div className="p-3 text-xs text-slate-400">Loading Android project tree...</div>
          ) : filteredFiles.length === 0 ? (
            <div className="p-3 text-xs text-slate-400">No matching files found.</div>
          ) : (
            <ul className="space-y-1">
              {filteredFiles.map((file) => {
                const isSelected = activeFile?.path === file.path;
                return (
                  <li key={file.path}>
                    <button
                      type="button"
                      onClick={() => setSelectedPath(file.path)}
                      className={`flex w-full items-center gap-2 rounded-lg px-2.5 py-2 text-left text-xs transition-colors ${
                        isSelected
                          ? 'bg-[#142B3B] text-[#2CC8F2] font-semibold'
                          : 'text-slate-300 hover:bg-white/5'
                      }`}
                    >
                      {file.language === 'bash' ? (
                        <Terminal className="h-3.5 w-3.5 shrink-0 text-[#2FE59B]" />
                      ) : (
                        <FileCode2 className="h-3.5 w-3.5 shrink-0 text-slate-400" />
                      )}
                      <span className="min-w-0 flex-1 truncate font-mono text-[11px]">
                        {file.name}
                      </span>
                    </button>
                  </li>
                );
              })}
            </ul>
          )}
        </div>

        {/* Code Viewer Pane */}
        <div className="flex flex-col overflow-hidden bg-[#070D14]">
          {activeFile ? (
            <>
              <div className="flex flex-wrap items-center justify-between gap-2 border-b border-[#1E2E3F] bg-[#0B141E] px-4 py-2.5">
                <div className="min-w-0">
                  <div className="truncate font-mono text-xs font-medium text-slate-200">
                    android-project/{activeFile.path}
                  </div>
                  <div className="text-[11px] text-slate-400 tabular-nums">
                    {activeFile.language.toUpperCase()} · {(activeFile.sizeBytes / 1024).toFixed(1)} KB
                  </div>
                </div>
                <div className="flex items-center gap-2 shrink-0">
                  <button
                    type="button"
                    onClick={handleCopy}
                    className="flex items-center gap-1.5 rounded-lg border border-[#223344] bg-[#111C28] px-3 py-1.5 text-xs font-medium text-slate-200 hover:border-[#2CC8F2]/60 whitespace-nowrap"
                  >
                    {copied ? (
                      <>
                        <Check className="h-3.5 w-3.5 text-[#2FE59B]" />
                        <span>Copied</span>
                      </>
                    ) : (
                      <>
                        <Copy className="h-3.5 w-3.5" />
                        <span>Copy</span>
                      </>
                    )}
                  </button>
                  <a
                    href={`/api/android-files/raw?path=${encodeURIComponent(activeFile.path)}`}
                    download={activeFile.name}
                    className="flex items-center gap-1.5 rounded-lg bg-[#18384A] px-3 py-1.5 text-xs font-medium text-[#2CC8F2] hover:bg-[#1E465C] whitespace-nowrap"
                  >
                    <Download className="h-3.5 w-3.5" />
                    <span>Download</span>
                  </a>
                </div>
              </div>

              <div className="flex-1 overflow-auto p-4 max-h-[640px]">
                <pre className="font-mono text-[11.5px] leading-relaxed text-slate-200">
                  <code>{activeFile.content}</code>
                </pre>
              </div>
            </>
          ) : (
            <div className="flex flex-1 items-center justify-center p-8 text-xs text-slate-400">
              Select a file from the Android project tree to inspect its source code.
            </div>
          )}
        </div>
      </div>
    </section>
  );
};
