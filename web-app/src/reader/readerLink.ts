import type { OfficeTradition } from "@/app/officeTradition.ts";
import type {
  OfficeReaderOutlineEntry,
  ReaderPageName,
} from "./presentation/index.ts";

export function readerLinkState(search: string) {
  const params = new URLSearchParams(search);
  const lang = params.get("lang");
  const edition = params.get("edition");
  return {
    page:
      lang === "en"
        ? ("english" as const)
        : lang === "la"
          ? ("latin" as const)
          : null,
    edition:
      edition === "1954"
        ? ("roman1954" as const)
        : edition === "1960"
          ? ("roman1960" as const)
          : null,
    section: params.get("section"),
  };
}

/** Lessons have a name common to both pages. Other parts use their source
 * section number, so repeated headings are unambiguous. */
export function readerSectionKey(entry: OfficeReaderOutlineEntry): string {
  if (entry.massReading) return entry.massReading;
  const lesson = /^(?:lectio|lesson)\s+(\d+)$/i.exec(
    entry.title.normalize("NFD").replace(/\p{M}/gu, "").trim(),
  );
  if (lesson) return `lesson-${lesson[1]}`;
  return entry.id.replace(/^.*?-(?=section-\d)/, "");
}

export function replaceReaderLink(
  edition: OfficeTradition,
  page: ReaderPageName,
  section: string | null,
) {
  const url = new URL(window.location.href);
  url.searchParams.set("lang", page === "english" ? "en" : "la");
  if (section) url.searchParams.set("section", section);
  else url.searchParams.delete("section");
  url.searchParams.set("edition", edition === "roman1954" ? "1954" : "1960");
  if (
    window.history.state?.officeReaderURL !== url.href ||
    window.location.href !== url.href
  ) {
    window.history.replaceState(
      { ...window.history.state, officeReaderURL: url.href },
      "",
      url,
    );
  }
}
