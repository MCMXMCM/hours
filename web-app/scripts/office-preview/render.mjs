// Also runs in the CloudFront Functions JavaScript 2.0 runtime.
export const previewHours = [
  "matins",
  "lauds",
  "prime",
  "terce",
  "sext",
  "none",
  "vespers",
  "compline",
];
const months = [
  "January",
  "February",
  "March",
  "April",
  "May",
  "June",
  "July",
  "August",
  "September",
  "October",
  "November",
  "December",
];

function escapeHTML(text) {
  return text
    .replace(/&/g, "&amp;")
    .replace(/</g, "&lt;")
    .replace(/>/g, "&gt;")
    .replace(/"/g, "&quot;");
}

export async function officePreview(kvs, date, hour, shell, edition, state) {
  if (previewHours.indexOf(hour) < 0) return null;
  return liturgyPreview(kvs, date, hour, null, shell, edition, state);
}

export async function massPreview(kvs, date, number, shell, edition, state) {
  if (number === undefined) number = 1;
  if (!Number.isInteger(number) || number < 1 || number > 9) return null;
  return liturgyPreview(kvs, date, null, number, shell, edition, state);
}

async function liturgyPreview(
  kvs,
  date,
  hour,
  massNumber,
  shell,
  edition,
  state,
) {
  edition = edition || "roman1960";
  state = state || {};
  if (
    !/^\d{4}-(0[1-9]|1[0-2])-(0[1-9]|[12]\d|3[01])$/.test(date) ||
    (edition !== "roman1960" && edition !== "roman1954")
  )
    return null;
  const code = edition.slice(-4);
  const year = date.slice(0, 4);
  const month = date.slice(5, 7);
  const day = Number(date.slice(8));
  let name;
  try {
    const stored = await kvs.get(code + "y" + year);
    const monthKey = code + (massNumber ? "s" : "m") + stored + "-" + month;
    const values = await kvs.get(monthKey);
    let id;
    if (massNumber) {
      const massIds = values.split(",")[day - 1] || "";
      id = massIds.slice((massNumber - 1) * 3, massNumber * 3);
    } else {
      const offset = ((day - 1) * 8 + previewHours.indexOf(hour)) * 3;
      id = values.slice(offset, offset + 3);
    }
    if (!/^[0-9a-z]{3}$/.test(id)) return null;
    name = await kvs.get("t" + id);
  } catch (error) {
    // Unknown date or missing data: route to the ordinary reader.
    return null;
  }
  if (!name) return null;
  const display = massNumber ? "Mass" : hour[0].toUpperCase() + hour.slice(1);
  const title = escapeHTML(massNumber ? name : display + " for " + name);
  const civilDate = months[Number(month) - 1] + " " + day + ", " + year;
  const fullTitle = title + " · " + civilDate;
  const query = [];
  const lang = state.lang === "en" || state.lang === "la" ? state.lang : "";
  if (lang) query.push("lang=" + lang);
  const section = state.section || "";
  const lesson = /^lesson-[1-9][0-9]?$/.test(section);
  let passage = "";
  if (massNumber && (section === "gospel" || section === "last-gospel")) {
    passage = section === "gospel" ? "the Gospel" : "the Last Gospel";
  } else if ((massNumber || hour === "matins") && lesson) {
    passage = "Lesson " + section.slice(7);
  }
  if (
    passage ||
    lesson ||
    (section.length <= 80 && /^section-\d+(?:-[a-z0-9]+)*$/.test(section))
  ) {
    query.push("section=" + section);
  }
  if (state.edition === code || code === "1954") query.push("edition=" + code);
  const path = massNumber
    ? "/mass/" + date + (massNumber > 1 ? "/" + massNumber : "")
    : "/office/" + date + "/" + hour;
  const url =
    "https://horarum.com" +
    path +
    (query.length ? "?" + query.join("&amp;") : "");
  const opening = passage
    ? "Open " +
      passage +
      (lang ? " in " + (lang === "en" ? "English" : "Latin") : "") +
      ". "
    : "";
  const description =
    opening +
    (massNumber
      ? "Read the Roman Missal in Latin and English under the "
      : "Pray " +
        display +
        " in Latin and English from the Roman Divine Office under the ") +
    code +
    " rubrics.";
  const image = "https://horarum.com/icons/hours-sext-header.png";
  const imageAlt =
    "Hours above the wheel of canonical hours at Sext under the midday sun";
  function og(name, content) {
    return '<meta property="og:' + name + '" content="' + content + '">';
  }
  function twitter(name, content) {
    return '<meta name="twitter:' + name + '" content="' + content + '">';
  }
  const card = [
    "<title>" + fullTitle + " | Hours</title>",
    og("type", "website"),
    og("site_name", "Hours"),
    og("title", fullTitle),
    og("description", description),
    og("url", url),
    og("image", image),
    og("image:type", "image/png"),
    og("image:width", "3840"),
    og("image:height", "1646"),
    og("image:alt", imageAlt),
    twitter("card", "summary_large_image"),
    twitter("title", fullTitle),
    twitter("description", description),
    twitter("image", image),
    twitter("image:alt", imageAlt),
  ].join("\n");
  const descriptionTag =
    '<meta name="description" content="' + description + '">';
  const descriptionPattern =
    /<meta\s+name="description"\s+content="[^"]*"\s*\/?>/i;
  return shell
    .replace(descriptionPattern, () => descriptionTag)
    .replace(/<title>[^<]*<\/title>/i, () => card);
}
