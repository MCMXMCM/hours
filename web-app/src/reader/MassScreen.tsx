import { useEffect, useMemo, useState } from "react";
import {
  Navigate,
  useLocation,
  useNavigate,
  useParams,
} from "react-router-dom";
import { useAppModel, useAppState, useServices } from "@/app/context.tsx";
import { massPath, parseMassRoute } from "@/app/routes.ts";
import type { OfficeTradition } from "@/app/officeTradition.ts";
import { massHeading } from "@/core/massTitle.ts";
import type { LocalDay, OfficeDocument } from "@/core/models.ts";
import { readerLinkState } from "./readerLink.ts";
import { CorpusError, type WebMassListing } from "@/data/corpus.ts";
import { Reader } from "./ReaderScreen.tsx";

/** A Mass as the choice among a day's Masses names it. */
function massName(listing: WebMassListing): string {
  return (
    listing.labelEnglish ??
    listing.label ??
    listing.titleEnglish ??
    listing.titleLatin
  );
}

type Loaded =
  | { readonly state: "loading" }
  | { readonly state: "failed"; readonly message: string }
  | {
      readonly state: "ready";
      readonly mass: OfficeDocument;
      readonly listings: readonly WebMassListing[];
    };

/** The Mass of a day, at `/mass/:date` or `/mass/:date/:number`. */
export default function MassScreen() {
  const params = useParams();
  const location = useLocation();
  const state = useAppState();
  const route = useMemo(
    () => parseMassRoute(params.date, params.number),
    [params.date, params.number],
  );
  if (!route) return <Navigate to="/" replace />;
  const edition =
    readerLinkState(location.search).edition ?? state.officeTradition;
  return (
    <MassForDay
      key={`${location.key}/${edition}`}
      route={route}
      edition={edition}
    />
  );
}

function MassForDay({
  route,
  edition,
}: {
  route: { day: LocalDay; index: number };
  edition: OfficeTradition;
}) {
  const navigate = useNavigate();
  const model = useAppModel();
  const state = useAppState();
  const { corpus } = useServices();
  const [loaded, setLoaded] = useState<Loaded>({ state: "loading" });

  useEffect(() => {
    let isCurrent = true;
    setLoaded({ state: "loading" });
    void (async () => {
      try {
        await model.start();
        const [listings, mass] = await Promise.all([
          corpus.masses(edition, route.day),
          corpus.mass(edition, route.day, route.index),
        ]);
        if (!isCurrent) return;
        // A shared language takes precedence inside the reader.
        model.beginMass();
        setLoaded({ state: "ready", mass, listings });
      } catch (error) {
        if (!isCurrent) return;
        setLoaded({
          state: "failed",
          message:
            error instanceof CorpusError && error.failure === "offline"
              ? "The Mass could not be loaded. Check the connection and try again."
              : "This Mass is not available.",
        });
      }
    })();
    return () => {
      isCurrent = false;
    };
  }, [corpus, edition, model, route]);

  if (loaded.state === "ready") {
    const choice =
      loaded.listings.length > 1 ? (
        <nav className="mass-choice" aria-label="The day's Masses">
          {loaded.listings.map((listing, index) => (
            <button
              key={listing.key}
              type="button"
              className="mass-choice__option"
              aria-current={index === route.index ? "page" : undefined}
              onClick={() => {
                if (index === route.index) return;
                const params = new URLSearchParams(window.location.search);
                params.set("edition", edition.slice(-4));
                params.delete("section");
                navigate(
                  {
                    pathname: massPath(route.day, index),
                    search: params.toString(),
                  },
                  { replace: true },
                );
              }}
            >
              {massName(listing)}
            </button>
          ))}
        </nav>
      ) : null;
    return (
      <Reader
        key={loaded.mass.id}
        office={loaded.mass}
        edition={edition}
        massHeading={massHeading(edition, loaded.listings[route.index])}
        // A Mass keeps the light of the Hour chosen on Home.
        skyHour={state.selectedHour}
        title="Missa"
        titleEnglish="Mass"
        header={choice}
        onClose={() => navigate("/")}
      />
    );
  }
  return (
    <main className="reader reader--unloaded">
      {loaded.state === "failed" ? (
        <div className="reader__status" role="alert">
          <h1>Mass unavailable</h1>
          <p>{loaded.message}</p>
          <button type="button" onClick={() => navigate("/")}>
            Back
          </button>
        </div>
      ) : (
        <div className="reader__status" role="status" aria-label="Loading">
          <span className="spinner" />
        </div>
      )}
    </main>
  );
}
