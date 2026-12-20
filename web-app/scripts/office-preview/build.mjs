// Build the social cards' small lookup table from the same Office and Missal entries the reader opens.
// Usage: node web-app/scripts/office-preview/build.mjs OUTPUT.json [CORPUS_DIRECTORY]
import { readFileSync, writeFileSync } from "node:fs";
import { join } from "node:path";
import { fileURLToPath } from "node:url";
import {
  perennialYearPlan,
  storedYear,
} from "../../../Tools/ContentCompiler/Sources/yearTypes.ts";
import {
  webCorpusPointerPath,
  webCorpusSchema,
  webEditionRubrics,
  webEditions,
  webMonthPath,
  webOfficePath,
  webOfficeSchema,
} from "../../../Tools/ContentCompiler/Sources/webCorpusFormat.ts";
import {
  LocalDays,
  ObservanceTitle,
  officeHours,
} from "../../src/core/models.ts";
import { massHeading } from "../../src/core/massTitle.ts";
import { previewHours } from "./render.mjs";

const [
  ,
  ,
  output,
  corpus = fileURLToPath(new URL("../../corpus/", import.meta.url)),
] = process.argv;
if (!output) throw new Error("Expected an output JSON path");
if (officeHours.join() !== previewHours.join())
  throw new Error("Reader hour order changed");
const read = (path) => JSON.parse(readFileSync(join(corpus, path), "utf8"));
const pointer = read(webCorpusPointerPath);
if (pointer.schema !== webCorpusSchema)
  throw new Error("Unsupported corpus schema");
const entries = new Map();
const titles = new Map();
let storedOffices = 0;
function put(key, value) {
  if (
    entries.has(key) ||
    Buffer.byteLength(key) > 512 ||
    Buffer.byteLength(value) > 1024
  ) {
    throw new Error("Invalid or repeated KVS entry: " + key);
  }
  entries.set(key, value);
}
function titleId(name) {
  if (!name) throw new Error("Missing preview title");
  if (!titles.has(name)) {
    const id = titles.size.toString(36).padStart(3, "0");
    if (id.length !== 3) throw new Error("Preview title dictionary exhausted");
    titles.set(name, id);
    put("t" + id, name);
  }
  return titles.get(name);
}
let scheduledMasses = 0;
for (const edition of webEditions) {
  const manifest = read(pointer.editions[edition].manifest);
  if (manifest.edition !== edition || manifest.schema !== webCorpusSchema) {
    throw new Error("Unexpected manifest for " + edition);
  }
  const code = edition.slice(-4);
  const first = Number(manifest.coverage.startDate.slice(0, 4));
  const last = Number(manifest.coverage.endDate.slice(0, 4));
  const plan = perennialYearPlan(first, last, manifest.storedYears);
  const months = manifest.storedYears.flatMap((year) =>
    Array.from(
      { length: 12 },
      (_, index) => year + "-" + String(index + 1).padStart(2, "0"),
    ),
  );
  if (
    months.length !== manifest.months.length ||
    months.some((month, i) => manifest.months[i] !== month)
  ) {
    throw new Error(
      "Incomplete " +
        edition +
        " calendar. Run make web-corpus for the full export.",
    );
  }
  for (let year = first; year <= last; year++) {
    put(code + "y" + year, String(storedYear(plan, year)));
  }
  const byOffice = new Map();
  function officeTitleId(key, hour) {
    if (!byOffice.has(key)) {
      const office = read(webOfficePath(key));
      if (
        office.schema !== webOfficeSchema ||
        office.hour !== hour ||
        office.sourceVersion.split(" · ")[0] !== webEditionRubrics[edition]
      ) {
        throw new Error("Office does not match edition or hour: " + key);
      }
      const name =
        office.observance?.titleEnglish ||
        ObservanceTitle.latin(
          office.observance?.titleLatin || office.contextLabel,
        );
      byOffice.set(key, titleId(name));
    }
    return byOffice.get(key);
  }
  for (const month of manifest.months) {
    const { days } = read(webMonthPath(edition, manifest.release, month));
    const monthLength = new Date(
      Date.UTC(+month.slice(0, 4), +month.slice(5), 0),
    ).getUTCDate();
    if (days.length !== monthLength)
      throw new Error("Incomplete month: " + month);
    let values = "";
    const massDays = [];
    for (const [index, day] of days.entries()) {
      if (
        LocalDays.description(day.date) !==
        month + "-" + String(index + 1).padStart(2, "0")
      ) {
        throw new Error("Unexpected date in " + month);
      }
      for (const hour of officeHours)
        values += officeTitleId(day.offices[hour], hour);
      const listings = day.masses ?? [];
      if (listings.length > 9)
        throw new Error("Too many Masses for the reader route");
      massDays.push(
        listings
          .map((listing) => titleId(massHeading(edition, listing)))
          .join(""),
      );
      scheduledMasses += listings.length;
    }
    put(code + "m" + month, values);
    // Each day lists three-character title IDs in Missal order. Empty days
    // retain their slot when a corpus was exported without its Missal.
    put(code + "s" + month, massDays.join(","));
  }
  storedOffices += byOffice.size;
}
const data = Array.from(entries, ([key, value]) => ({ key, value }));
const bytes = data.reduce(
  (sum, { key, value }) =>
    sum + Buffer.byteLength(key) + Buffer.byteLength(value),
  0,
);
const json = JSON.stringify({ data });
if (Math.max(bytes, Buffer.byteLength(json)) > 5 * 1024 * 1024) {
  throw new Error("Office preview index exceeds the CloudFront store limit");
}
writeFileSync(output, json);
console.log(
  `${data.length} keys, ${bytes} bytes of keys and values, ${Buffer.byteLength(json)} bytes of import JSON, ${titles.size} titles, ${storedOffices} stored Offices, ${scheduledMasses} scheduled Masses in stored years`,
);
