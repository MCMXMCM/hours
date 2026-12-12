import type { WebEdition, WebMassListing } from "@compiler/webCorpusFormat.ts";

export function isGoodFridayLiturgy(listing: WebMassListing): boolean {
  return (
    listing.titleLatin === "Feria Sexta in Passione et Morte Domini" ||
    listing.titleLatin === "Feria Sexta in Parasceve"
  );
}

/** The selected Missal entry includes the formulary on days with several Masses. */
export function massHeading(
  edition: WebEdition,
  listing: WebMassListing,
): string {
  if (isGoodFridayLiturgy(listing)) {
    return edition === "roman1954"
      ? "Good Friday — Mass of the Presanctified"
      : "Good Friday — Solemn Liturgy of the Passion and Death of the Lord";
  }
  const name = listing.titleEnglish ?? listing.titleLatin;
  return name === "The Chrism Mass" ? name : `Mass for ${name}`;
}
