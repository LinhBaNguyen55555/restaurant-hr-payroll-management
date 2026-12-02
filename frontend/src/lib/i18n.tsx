import { useEffect, useState, type ReactNode } from "react";
import { Globe2 } from "lucide-react";
import type { Role } from "./api";
import {
  I18nContext,
  roleTranslations,
  translations,
  useI18n,
  type Language,
} from "./i18n-data";

export function I18nProvider({ children }: { children: ReactNode }) {
  const [lang, setLangState] = useState<Language>(() => {
    try {
      const saved = localStorage.getItem("atelier_language");
      return saved === "vi" ? "vi" : "de";
    } catch {
      return "de";
    }
  });

  useEffect(() => {
    document.documentElement.lang = lang;
  }, [lang]);

  const setLang = (next: Language) => {
    setLangState(next);
    try {
      localStorage.setItem("atelier_language", next);
    } catch {}
  };

  const toggleLang = () => {
    setLang(lang === "de" ? "vi" : "de");
  };

  const t = (key: string, deFallback?: string): string => {
    const entry = (translations as Record<string, { de: string; vi: string }>)[key];
    if (entry) {
      return lang === "vi" ? entry.vi : entry.de;
    }
    return deFallback || key;
  };

  const roleName = (role: Role): string => {
    const entry = roleTranslations[role];
    if (!entry) return role;
    return lang === "vi" ? entry.vi : entry.de;
  };

  return (
    <I18nContext.Provider value={{ lang, setLang, toggleLang, t, roleName }}>
      {children}
    </I18nContext.Provider>
  );
}

export function LanguageSwitcher({ className = "" }: { className?: string }) {
  const { lang, toggleLang } = useI18n();

  return (
    <button
      type="button"
      className={`locale-button flex items-center gap-1.5 font-medium transition-colors ${className}`}
      onClick={toggleLang}
      title={lang === "de" ? "Chuyển sang Tiếng Việt" : "Zu Deutsch wechseln"}
      aria-label="Sprache wechseln / Chuyển ngôn ngữ"
    >
      <Globe2 size={15} />
      <span>{lang === "de" ? "DE" : "VI"}</span>
    </button>
  );
}
