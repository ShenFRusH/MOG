import React, { useMemo, useState } from 'react';
import { ChevronDown, ChevronUp, ExternalLink, Search, X } from 'lucide-react';
import {
  CATEGORY_LABELS,
  CHANGELOG_ENTRIES,
  RELEASES_URL,
  REPO_SLUG,
  REPO_URL,
  ROADMAP_ITEMS,
  type ChangeCategory,
} from './data/changelog';

const FILTER_KEYS: Array<'all' | ChangeCategory> = [
  'all',
  'graphics',
  'gameplay',
  'build',
  'fixes',
];

const APP_VERSION = __APP_VERSION_INFO__;

export function App() {
  const [activeCategory, setActiveCategory] = useState<'all' | ChangeCategory>('all');
  const [query, setQuery] = useState('');
  const [expandedIds, setExpandedIds] = useState<Record<string, boolean>>({
    'updater-signature-mismatch-fix': true,
  });

  const filteredEntries = useMemo(() => {
    const q = query.trim().toLowerCase();
    return CHANGELOG_ENTRIES.filter((entry) => {
      if (activeCategory !== 'all' && entry.category !== activeCategory) {
        return false;
      }
      if (!q) return true;
      return (
        entry.title.toLowerCase().includes(q) ||
        entry.summary.toLowerCase().includes(q) ||
        entry.version.toLowerCase().includes(q) ||
        entry.details.some((d) => d.toLowerCase().includes(q)) ||
        entry.files.some((f) => f.toLowerCase().includes(q))
      );
    });
  }, [activeCategory, query]);

  const toggleEntry = (id: string) => {
    setExpandedIds((prev) => ({ ...prev, [id]: !prev[id] }));
  };

  const resetFilters = () => {
    setActiveCategory('all');
    setQuery('');
  };

  const expandAll = () => {
    const next: Record<string, boolean> = {};
    for (const entry of filteredEntries) next[entry.id] = true;
    setExpandedIds((prev) => ({ ...prev, ...next }));
  };

  const collapseAll = () => {
    setExpandedIds({});
  };

  return (
    <div className="min-h-screen bg-[#111113] text-[#E8E3DA]">
      <header className="sticky top-0 z-20 border-b border-[#E8E3DA]/10 bg-[#111113]/92 backdrop-blur-md">
        <div className="mx-auto flex h-16 max-w-5xl items-center justify-between gap-8 px-6">
          <a
            href="#top"
            className="font-serif text-xl font-semibold tracking-wide text-[#F3EFE8] whitespace-nowrap shrink-0"
          >
            Железный Обет
          </a>

          <nav
            aria-label="Основная навигация"
            className="hidden items-center gap-6 text-sm text-[#B7B0A4] md:flex"
          >
            <a
              href="#changelog"
              className="transition-colors hover:text-[#F3EFE8] whitespace-nowrap shrink-0"
            >
              Журнал
            </a>
            <a
              href="#overview"
              className="transition-colors hover:text-[#F3EFE8] whitespace-nowrap shrink-0"
            >
              Версия
            </a>
            <a
              href="#roadmap"
              className="transition-colors hover:text-[#F3EFE8] whitespace-nowrap shrink-0"
            >
              Планы
            </a>
            <a
              href="#build"
              className="transition-colors hover:text-[#F3EFE8] whitespace-nowrap shrink-0"
            >
              Сборка
            </a>
          </nav>

          <a
            href={RELEASES_URL}
            target="_blank"
            rel="noopener noreferrer"
            className="inline-flex items-center gap-2 rounded-md bg-[#C27D4A] px-4 py-2 text-xs font-semibold text-[#111113] transition-colors hover:bg-[#D18D5B] whitespace-nowrap shrink-0 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[#C27D4A]"
          >
            <span>Релизы APK</span>
            <ExternalLink className="h-3.5 w-3.5" aria-hidden="true" />
          </a>
        </div>
      </header>

      <main id="top" className="mx-auto max-w-5xl px-6 pb-20 pt-12 md:pt-16">
        <section id="overview" className="border-b border-[#E8E3DA]/10 pb-12">
          <p className="text-xs font-medium text-[#A8A29E]">
            <span>{REPO_SLUG}</span>
            <span className="mx-2 text-[#6B655D]" aria-hidden="true">·</span>
            <span>Android / Kotlin / OpenGL ES</span>
            <span className="mx-2 text-[#6B655D]" aria-hidden="true">·</span>
            <span>Этап {APP_VERSION.stage}</span>
          </p>

          <h1
            className="mt-4 max-w-3xl font-serif text-4xl font-semibold leading-[1.08] tracking-tight text-[#F3EFE8] sm:text-5xl lg:text-6xl"
            style={{ textWrap: 'balance' }}
          >
            Журнал изменений и аудита сборки
          </h1>

          <p className="mt-5 max-w-2xl text-base leading-relaxed text-[#C4BDB1]">
            Актуальная хронология правок для 3D изометрической экшен-RPG «Железный Обет».
            Номер версии подтягивается напрямую из <span className="font-mono text-sm text-[#E8E3DA]">gradle.properties</span>,
            а сборка APK выполняется в GitHub Actions.
          </p>

          <dl className="mt-10 grid grid-cols-2 gap-x-8 gap-y-6 border-t border-[#E8E3DA]/10 pt-8 sm:grid-cols-4">
            <div>
              <dt className="text-xs text-[#9C9589]">Текущая версия</dt>
              <dd className="mt-1.5 font-mono text-xl font-medium text-[#F3EFE8] tabular-nums">
                {APP_VERSION.full}
              </dd>
            </div>
            <div>
              <dt className="text-xs text-[#9C9589]">Этап разработки</dt>
              <dd className="mt-1.5 font-mono text-xl font-medium text-[#F3EFE8]">
                {APP_VERSION.stage}
              </dd>
            </div>
            <div>
              <dt className="text-xs text-[#9C9589]">Карта теней</dt>
              <dd className="mt-1.5 font-mono text-xl font-medium text-[#F3EFE8] tabular-nums">
                512×512
              </dd>
            </div>
            <div>
              <dt className="text-xs text-[#9C9589]">Записей в журнале</dt>
              <dd className="mt-1.5 font-mono text-xl font-medium text-[#F3EFE8] tabular-nums">
                {CHANGELOG_ENTRIES.length}
              </dd>
            </div>
          </dl>
        </section>

        <section id="changelog" className="pt-12">
          <div className="flex flex-col gap-5 md:flex-row md:items-end md:justify-between">
            <div>
              <h2 className="font-serif text-3xl font-semibold tracking-tight text-[#F3EFE8]">
                Последние правки
              </h2>
              <p className="mt-1 text-sm text-[#A8A29E]">
                Показано <span className="font-mono tabular-nums text-[#E8E3DA]">{filteredEntries.length}</span> из{' '}
                <span className="font-mono tabular-nums text-[#E8E3DA]">{CHANGELOG_ENTRIES.length}</span> записей
              </p>
            </div>

            <div className="flex items-center gap-4 text-xs text-[#A8A29E]">
              <button
                type="button"
                onClick={expandAll}
                className="underline-offset-4 transition-colors hover:text-[#F3EFE8] hover:underline whitespace-nowrap shrink-0 cursor-pointer"
              >
                Развернуть все
              </button>
              <span className="text-[#4F4A44]" aria-hidden="true">/</span>
              <button
                type="button"
                onClick={collapseAll}
                className="underline-offset-4 transition-colors hover:text-[#F3EFE8] hover:underline whitespace-nowrap shrink-0 cursor-pointer"
              >
                Свернуть все
              </button>
            </div>
          </div>

          <div className="mt-6 flex flex-col gap-4 lg:flex-row lg:items-center lg:justify-between">
            <div
              role="tablist"
              aria-label="Фильтр изменений по категориям"
              className="flex flex-wrap items-center gap-1 rounded-lg bg-[#19191D] p-1"
            >
              {FILTER_KEYS.map((key) => {
                const isActive = activeCategory === key;
                return (
                  <button
                    key={key}
                    type="button"
                    role="tab"
                    aria-selected={isActive}
                    onClick={() => setActiveCategory(key)}
                    className={`rounded-md px-3.5 py-2 text-xs font-medium transition-colors whitespace-nowrap shrink-0 cursor-pointer focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[#C27D4A] ${
                      isActive
                        ? 'bg-[#C27D4A] text-[#111113]'
                        : 'text-[#B7B0A4] hover:text-[#F3EFE8]'
                    }`}
                  >
                    {CATEGORY_LABELS[key]}
                  </button>
                );
              })}
            </div>

            <div className="relative w-full lg:w-72">
              <Search
                className="pointer-events-none absolute left-3 top-1/2 h-4 w-4 -translate-y-1/2 text-[#8C857A]"
                aria-hidden="true"
              />
              <input
                type="search"
                value={query}
                onChange={(e) => setQuery(e.target.value)}
                placeholder="Поиск по тексту или файлу..."
                aria-label="Поиск по журналу изменений"
                className="w-full rounded-lg border border-[#E8E3DA]/12 bg-[#16161A] py-2 pl-9 pr-9 text-sm text-[#F3EFE8] placeholder:text-[#7E776C] transition-colors focus:border-[#C27D4A]/70 focus:outline-none"
              />
              {query && (
                <button
                  type="button"
                  onClick={() => setQuery('')}
                  aria-label="Очистить поиск"
                  className="absolute right-2.5 top-1/2 -translate-y-1/2 rounded p-1 text-[#8C857A] transition-colors hover:text-[#F3EFE8] cursor-pointer"
                >
                  <X className="h-3.5 w-3.5" aria-hidden="true" />
                </button>
              )}
            </div>
          </div>

          <div className="mt-8 divide-y divide-[#E8E3DA]/10 border-t border-b border-[#E8E3DA]/10">
            {filteredEntries.length === 0 ? (
              <div className="py-12 text-center">
                <p className="text-sm text-[#B7B0A4]">По заданному фильтру записей не найдено.</p>
                <button
                  type="button"
                  onClick={resetFilters}
                  className="mt-4 rounded-md border border-[#E8E3DA]/20 px-4 py-2 text-xs font-medium text-[#E8E3DA] transition-colors hover:border-[#C27D4A] hover:text-[#F3EFE8] cursor-pointer"
                >
                  Сбросить фильтры
                </button>
              </div>
            ) : (
              filteredEntries.map((entry) => {
                const isExpanded = Boolean(expandedIds[entry.id]);
                return (
                  <article key={entry.id} className="py-7">
                    <div className="grid grid-cols-1 gap-4 md:grid-cols-[140px_1fr] md:gap-8">
                      <div className="flex flex-row items-baseline gap-3 md:flex-col md:gap-1">
                        <span className="font-mono text-sm font-medium text-[#C27D4A] tabular-nums">
                          v{entry.version}
                        </span>
                        <span className="text-xs text-[#9C9589]">
                          {entry.categoryLabel}
                          <span className="mx-1.5 text-[#5A554E]" aria-hidden="true">·</span>
                          {entry.scope}
                        </span>
                      </div>

                      <div>
                        <button
                          type="button"
                          onClick={() => toggleEntry(entry.id)}
                          aria-expanded={isExpanded}
                          className="group flex w-full items-start justify-between gap-4 text-left cursor-pointer focus-visible:outline-2 focus-visible:outline-offset-4 focus-visible:outline-[#C27D4A]"
                        >
                          <h3 className="font-serif text-2xl font-semibold leading-snug text-[#F3EFE8] transition-colors group-hover:text-[#D99B6D]">
                            {entry.title}
                          </h3>
                          <span className="mt-1 inline-flex items-center gap-1 text-xs font-medium text-[#9C9589] transition-colors group-hover:text-[#F3EFE8] whitespace-nowrap shrink-0">
                            <span>{isExpanded ? 'Скрыть' : 'Детали'}</span>
                            {isExpanded ? (
                              <ChevronUp className="h-4 w-4" aria-hidden="true" />
                            ) : (
                              <ChevronDown className="h-4 w-4" aria-hidden="true" />
                            )}
                          </span>
                        </button>

                        <p className="mt-2.5 max-w-2xl text-sm leading-relaxed text-[#C4BDB1]">
                          {entry.summary}
                        </p>

                        {isExpanded && (
                          <div className="mt-5 rounded-lg bg-[#17171B] px-5 py-4">
                            <ul className="space-y-2.5 text-sm leading-relaxed text-[#D8D2C8]">
                              {entry.details.map((item, idx) => (
                                <li key={idx} className="flex gap-3">
                                  <span
                                    className="font-mono text-xs text-[#9C9589] pt-0.5 tabular-nums shrink-0"
                                    aria-hidden="true"
                                  >
                                    {String(idx + 1).padStart(2, '0')}
                                  </span>
                                  <span>{item}</span>
                                </li>
                              ))}
                            </ul>

                            <div className="mt-4 border-t border-[#E8E3DA]/8 pt-3 text-xs text-[#9C9589]">
                              <span className="mr-2 text-[#B7B0A4]">Затронутые файлы:</span>
                              <span className="font-mono leading-relaxed text-[#CFC8BC]">
                                {entry.files.join(' · ')}
                              </span>
                            </div>
                          </div>
                        )}
                      </div>
                    </div>
                  </article>
                );
              })
            )}
          </div>
        </section>

        <section id="roadmap" className="grid grid-cols-1 gap-10 border-b border-[#E8E3DA]/10 py-14 lg:grid-cols-[1.2fr_0.8fr]">
          <div>
            <h2 className="font-serif text-3xl font-semibold tracking-tight text-[#F3EFE8]">
              Дорожная карта
            </h2>
            <p className="mt-2 max-w-xl text-sm text-[#A8A29E]">
              Следующие технические задачи из README для Android SDK и целевых устройств.
            </p>

            <ol className="mt-6 divide-y divide-[#E8E3DA]/8">
              {ROADMAP_ITEMS.map((item) => (
                <li key={item.index} className="flex gap-4 py-4">
                  <span className="font-mono text-xs text-[#C27D4A] pt-1 tabular-nums shrink-0">
                    {item.index}
                  </span>
                  <div>
                    <h3 className="text-sm font-semibold text-[#EFEAE2]">{item.title}</h3>
                    <p className="mt-1 text-sm leading-relaxed text-[#A8A29E]">{item.note}</p>
                  </div>
                </li>
              ))}
            </ol>
          </div>

          <aside id="build" className="rounded-lg bg-[#17171B] p-6 self-start">
            <h2 className="font-serif text-2xl font-semibold text-[#F3EFE8]">
              Сборка Android APK
            </h2>
            <p className="mt-2 text-sm leading-relaxed text-[#B7B0A4]">
              Веб-предпросмотр служит только для чтения журнала изменений. Исходный код игры на
              Kotlin/Compose и OpenGL ES не затронут.
            </p>

            <dl className="mt-5 space-y-3 border-t border-[#E8E3DA]/10 pt-5 text-sm">
              <div className="flex items-center justify-between gap-4">
                <dt className="text-[#9C9589]">Репозиторий</dt>
                <dd>
                  <a
                    href={REPO_URL}
                    target="_blank"
                    rel="noopener noreferrer"
                    className="font-mono text-xs text-[#E8E3DA] underline decoration-[#E8E3DA]/30 underline-offset-4 transition-colors hover:text-[#C27D4A] hover:decoration-[#C27D4A]"
                  >
                    {REPO_SLUG}
                  </a>
                </dd>
              </div>
              <div className="flex items-center justify-between gap-4">
                <dt className="text-[#9C9589]">Workflow</dt>
                <dd className="font-mono text-xs text-[#E8E3DA]">build-apk.yml</dd>
              </div>
              <div className="flex items-center justify-between gap-4">
                <dt className="text-[#9C9589]">Задача Gradle</dt>
                <dd className="font-mono text-xs text-[#E8E3DA]">:app:assembleDebug</dd>
              </div>
              <div className="flex items-center justify-between gap-4">
                <dt className="text-[#9C9589]">Версия в gradle</dt>
                <dd className="font-mono text-xs text-[#E8E3DA] tabular-nums">
                  {APP_VERSION.full}
                </dd>
              </div>
            </dl>

            <a
              href={RELEASES_URL}
              target="_blank"
              rel="noopener noreferrer"
              className="mt-6 inline-flex w-full items-center justify-center gap-2 rounded-md border border-[#E8E3DA]/18 px-4 py-2.5 text-xs font-semibold text-[#F3EFE8] transition-colors hover:border-[#C27D4A] hover:text-[#C27D4A]"
            >
              <span>Открыть страницу релизов</span>
              <ExternalLink className="h-3.5 w-3.5" aria-hidden="true" />
            </a>
          </aside>
        </section>
      </main>

      <footer className="mx-auto flex max-w-5xl flex-col items-start justify-between gap-3 px-6 pb-10 text-xs text-[#8C857A] sm:flex-row sm:items-center">
        <span>Железный Обет · Предпросмотр журнала изменений</span>
        <a
          href={REPO_URL}
          target="_blank"
          rel="noopener noreferrer"
          className="transition-colors hover:text-[#E8E3DA]"
        >
          github.com/{REPO_SLUG}
        </a>
      </footer>
    </div>
  );
}
export default App;
