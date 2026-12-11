// Genera presentation/Homework5-JoinableTableSearch.pptx a partire dai report in ../results.
// Uso: cd presentation && npm install && npm run build
const fs = require("fs");
const path = require("path");
const pptxgen = require("pptxgenjs");
const React = require("react");
const ReactDOMServer = require("react-dom/server");
const sharp = require("sharp");
const fa = require("react-icons/fa");
const { applyTheme } = require("./apply-theme.js");

const RESULTS = path.join(__dirname, "..", "results");
const load = (f) => JSON.parse(fs.readFileSync(path.join(RESULTS, f), "utf8"));
const ds = load("dataset-stats.json");
const ix = load("index-stats.json");
const ing = load("indexing.json");
const ev = load("evaluation.json");

// ------------------------------------------------------------------ tema
const HEX = {
  ink: "14213D", amber: "FCA311", teal: "2A9D8F", coral: "E76F51",
  sky: "8ECAE6", slate: "5C677D", light: "EEF1F6", white: "FFFFFF",
};
const THEME = {
  name: "Joinable Table Search",
  headFontFace: "Cambria",
  bodyFontFace: "Calibri",
  colors: {
    dk1: "1B1B1B", lt1: HEX.white, dk2: HEX.ink, lt2: HEX.light,
    accent1: HEX.amber, accent2: HEX.teal, accent3: HEX.coral, accent4: HEX.sky,
    accent5: HEX.slate, accent6: "264653", hlink: HEX.teal, folHlink: HEX.slate,
  },
};

const pres = new pptxgen();
pres.layout = "LAYOUT_WIDE"; // 13.33 x 7.5
pres.title = "Joinable Table Search con MergeList";
pres.subject = "Ingegneria dei Dati - Homework 5";
pres.author = "Alessio Pecilli, Matteo Cerretani, Alessio Natale Scarpa";
pres.theme = { headFontFace: THEME.headFontFace, bodyFontFace: THEME.bodyFontFace };
const C = pres.SchemeColor;
const W = 13.333;

// ------------------------------------------------------------------ helper
const compact = (n) => (n >= 1e6 ? fmt(n / 1e6, 1) + " M" : fmt(n));
const fmt = (n, d = 0) => Number(n).toLocaleString("it-IT", { maximumFractionDigits: d, minimumFractionDigits: d });
const pct = (x, d = 1) => fmt(x * 100, d) + "%";

async function icon(Comp, color = "#FFFFFF", size = 256) {
  const svg = ReactDOMServer.renderToStaticMarkup(React.createElement(Comp, { color, size: String(size) }));
  const png = await sharp(Buffer.from(svg)).png().toBuffer();
  return "image/png;base64," + png.toString("base64");
}

/** Icona dentro un cerchio colorato (motivo ricorrente della presentazione). */
async function iconCircle(slide, Comp, x, y, d, fill = C.accent1, color = "#14213D") {
  slide.addShape(pres.shapes.OVAL, { x, y, w: d, h: d, fill: { color: fill }, line: { color: fill, width: 0 } });
  const pad = d * 0.24;
  slide.addImage({ data: await icon(Comp, color), x: x + pad, y: y + pad, w: d - 2 * pad, h: d - 2 * pad });
}

/** Raggruppa una distribuzione {valore: frequenza} in fasce. */
function bucketize(dist, buckets) {
  const out = buckets.map(() => 0);
  for (const [k, v] of Object.entries(dist)) {
    const n = Number(k);
    const i = buckets.findIndex(([lo, hi]) => n >= lo && n <= hi);
    if (i >= 0) out[i] += v;
  }
  return out;
}
const label = ([lo, hi]) => (hi === Infinity ? `>${lo - 1}` : lo === hi ? `${lo}` : `${lo}-${hi}`);

const AXIS = {
  catAxisLabelColor: "5C677D", valAxisLabelColor: "5C677D",
  catAxisLabelFontFace: "+mn-lt", valAxisLabelFontFace: "+mn-lt",
  catAxisLabelFontSize: 11, valAxisLabelFontSize: 10,
  valGridLine: { color: "E3E7EE", size: 0.75 }, catGridLine: { style: "none" },
  dataLabelFontFace: "+mn-lt", dataLabelFontSize: 10, dataLabelColor: "14213D",
  titleFontFace: "+mn-lt", titleFontSize: 13, titleColor: "14213D",
};

// ------------------------------------------------------------------ layout
const FOOTER = "Ingegneria dei Dati · Homework 5 · Joinable Table Search";
pres.defineSlideMaster({
  title: "TITLE",
  background: { color: C.text2 },
  objects: [
    { placeholder: { options: { name: "title", type: "title", x: 0.8, y: 2.2, w: 11.7, h: 1.6, fontFace: THEME.headFontFace, fontSize: 48, bold: true, color: C.background1, valign: "bottom", align: "left" }, text: "" } },
    { placeholder: { options: { name: "body", type: "body", x: 0.8, y: 3.95, w: 11.7, h: 1.4, fontSize: 20, color: C.accent1, valign: "top" }, text: "" } },
  ],
});
pres.defineSlideMaster({
  title: "SECTION",
  background: { color: C.text2 },
  objects: [
    { placeholder: { options: { name: "title", type: "title", x: 2.6, y: 2.75, w: 9.9, h: 1.2, fontFace: THEME.headFontFace, fontSize: 40, bold: true, color: C.background1, valign: "middle", align: "left" }, text: "" } },
    { placeholder: { options: { name: "body", type: "body", x: 2.6, y: 3.95, w: 9.9, h: 0.8, fontSize: 18, color: C.accent4, valign: "top" }, text: "" } },
  ],
});
pres.defineSlideMaster({
  title: "CONTENT",
  background: { color: C.background1 },
  objects: [
    { placeholder: { options: { name: "title", type: "title", x: 0.6, y: 0.35, w: 12.1, h: 0.85, fontFace: THEME.headFontFace, fontSize: 32, bold: true, color: C.text2, valign: "middle", align: "left", margin: 0 }, text: "" } },
    { text: { text: FOOTER, options: { x: 0.6, y: 7.0, w: 8, h: 0.3, fontSize: 10, color: C.accent5, margin: 0 } } },
  ],
  slideNumber: { x: 12.2, y: 7.0, w: 0.5, h: 0.3, fontSize: 10, color: C.accent5, align: "right" },
});

function content(title, section) {
  const s = pres.addSlide({ masterName: "CONTENT", sectionTitle: section });
  s.addText(title, { placeholder: "title" });
  return s;
}

/** Riquadro "commento" a destra dei grafici: titoletto + punti. */
function commentary(slide, x, y, w, h, heading, points) {
  slide.addShape(pres.shapes.ROUNDED_RECTANGLE, { x, y, w, h, rectRadius: 0.12, fill: { color: C.background2 }, line: { color: C.background2, width: 0 } });
  slide.addText(heading, { x: x + 0.3, y: y + 0.25, w: w - 0.6, h: 0.45, fontSize: 18, bold: true, color: C.text2, margin: 0, isTextBox: true });
  slide.addText(points.map((p, i) => ({ text: p, options: { bullet: true, breakLine: i < points.length - 1 } })),
    { x: x + 0.3, y: y + 0.8, w: w - 0.6, h: h - 1.0, fontSize: 14, color: "1B1B1B", valign: "top", paraSpaceAfter: 8, margin: 0, isTextBox: true });
}

/** Grande numero con etichetta (stat callout). */
function stat(slide, x, y, w, value, labelText, color = C.text2) {
  slide.addText(value, { x, y, w, h: 0.95, fontFace: THEME.headFontFace, fontSize: 40, bold: true, color, margin: 0, isTextBox: true });
  slide.addText(labelText, { x, y: y + 0.95, w, h: 0.5, fontSize: 13, color: C.accent5, margin: 0, valign: "top", isTextBox: true });
}

function barChart(slide, labels, values, opts) {
  slide.addChart(pres.charts.BAR, [{ name: opts.series || "valore", labels, values }], {
    x: opts.x, y: opts.y, w: opts.w, h: opts.h, barDir: opts.barDir || "col",
    chartColors: [opts.color || HEX.teal], showLegend: false,
    showTitle: !!opts.title, title: opts.title,
    showValue: opts.showValue !== false, dataLabelPosition: "outEnd", dataLabelFormatCode: opts.fmt || "#,##0",
    valAxisLabelFormatCode: opts.axisFmt || "#,##0", valAxisHidden: !!opts.valAxisHidden,
    catAxisTitle: opts.catTitle, showCatAxisTitle: !!opts.catTitle, catAxisTitleFontSize: 11, catAxisTitleColor: "5C677D",
    valAxisTitle: opts.valTitle, showValAxisTitle: !!opts.valTitle, valAxisTitleFontSize: 11, valAxisTitleColor: "5C677D",
    barGapWidthPct: 45, ...AXIS,
  });
}

// ------------------------------------------------------------------ dati derivati
const dist = ds.distributions;
const sum = ds.summaries;
const corrFull = ev.correctnessFullIndex;
const corrBrute = ev.correctnessBruteForce;
const eff = ev.efficiency;
const effq = ev.effectiveness;
// le chiavi numeriche ("0", "1", ...) di un oggetto JS perdono l'ordine: si riordina per frequenza
const topTokens = Object.entries(ix.mostFrequentTokens).sort((a, b) => b[1] - a[1]);
const qLabel = (b) => (b === "1-5" ? "5" : b); // le query hanno |Q| >= 5

(async () => {
  // ================================================================ 1. Titolo
  pres.addSection({ title: "Introduzione" });
  let s = pres.addSlide({ masterName: "TITLE", sectionTitle: "Introduzione" });
  s.addText("Joinable Table Search con MergeList", { placeholder: "title" });
  s.addText("Homework 5 · Ingegneria dei Dati\nAlessio Pecilli · Matteo Cerretani · Alessio Natale Scarpa\nApache Lucene 10 · Java 21 · dataset “tables” del progetto Mentor", { placeholder: "body" });
  await iconCircle(s, fa.FaProjectDiagram, 0.8, 0.8, 1.1);
  s.addNotes("Presentiamo l'implementazione dell'algoritmo MergeList per la ricerca di tabelle joinabili, realizzata in Java su Apache Lucene e valutata sull'intero dataset tables di Mentor (550 mila tabelle).");

  // ================================================================ 2. Problema
  s = content("Il problema: trovare colonne joinabili", "Introduzione");
  s.addText([
    { text: "Data una colonna query ", options: {} },
    { text: "Q", options: { bold: true } },
    { text: " e le colonne ", options: {} },
    { text: "X ∈ Ω", options: { bold: true } },
    { text: " di un data lake, restituire le ", options: {} },
    { text: "k colonne con overlap |Q ∩ X| massimo", options: { bold: true, color: C.accent3 } },
  ], { x: 0.6, y: 1.4, w: 12.1, h: 0.6, fontSize: 18, color: "1B1B1B", margin: 0, isTextBox: true });
  // diagramma Q vs X / X'
  const venn = async (x, title, bigX, note) => {
    s.addShape(pres.shapes.ROUNDED_RECTANGLE, { x, y: 2.3, w: 5.8, h: 3.4, rectRadius: 0.15, fill: { color: C.background2 }, line: { color: C.background2, width: 0 } });
    s.addText(title, { x: x + 0.3, y: 2.45, w: 5.2, h: 0.4, fontSize: 16, bold: true, color: C.text2, margin: 0, isTextBox: true });
    s.addShape(pres.shapes.OVAL, { x: x + 0.7, y: 2.95, w: 2.1, h: 2.1, fill: { color: C.accent1, transparency: 35 }, line: { color: C.accent1, width: 1.5 } });
    const d = bigX ? 2.6 : 1.8;
    s.addShape(pres.shapes.OVAL, { x: x + 2.25, y: 4.0 - d / 2, w: d, h: d, fill: { color: C.accent2, transparency: 45 }, line: { color: C.accent2, width: 1.5 } });
    s.addText("Q", { x: x + 0.9, y: 3.75, w: 0.6, h: 0.5, fontSize: 20, bold: true, color: C.text2, margin: 0, isTextBox: true });
    s.addText(bigX ? "X′" : "X", { x: x + 2.25 + d - 0.9, y: 3.75, w: 0.6, h: 0.5, fontSize: 20, bold: true, color: C.text2, margin: 0, isTextBox: true });
    s.addText(note, { x: x + 0.3, y: 5.3, w: 5.2, h: 0.4, fontSize: 13, color: "1B1B1B", margin: 0, isTextBox: true });
  };
  await venn(0.6, "Colonna piccola", false, "|Q ∩ X| = 3 · Jaccard alta");
  await venn(6.9, "Colonna grande", true, "|Q ∩ X′| = 3 · Jaccard bassa");
  s.addText("Stessa intersezione ⇒ stesso numero di tuple nel join: l'overlap non penalizza le colonne grandi, la Jaccard sì. Il problema diventa una top-k overlap set similarity search.",
    { x: 0.6, y: 5.95, w: 12.1, h: 0.8, fontSize: 15, italic: true, color: C.accent5, margin: 0, isTextBox: true });
  s.addNotes("La misura di joinabilità è l'overlap: a parità di valori in comune il join produce le stesse tuple, indipendentemente dalla dimensione della colonna candidata.");

  // ================================================================ 3. Agenda
  s = content("Percorso della presentazione", "Introduzione");
  const agenda = [
    [fa.FaDatabase, "Il dataset “tables”", "Statistiche su tabelle, righe, colonne, nulli e valori distinti"],
    [fa.FaCogs, "Il sistema", "MergeList sulle strutture di Lucene, architettura riusabile"],
    [fa.FaMountain, "Sfide", "Problemi tecnici e metodologici affrontati"],
    [fa.FaFlask, "Valutazione", "Correttezza, efficienza ed efficacia: obiettivi e metriche"],
    [fa.FaPlay, "Demo live", "Ricerca interattiva sull'indice completo"],
  ];
  for (let i = 0; i < agenda.length; i++) {
    const y = 1.5 + i * 1.05;
    await iconCircle(s, agenda[i][0], 0.9, y, 0.75);
    s.addText(agenda[i][1], { x: 1.95, y: y - 0.02, w: 6, h: 0.42, fontSize: 20, bold: true, color: C.text2, margin: 0, isTextBox: true });
    s.addText(agenda[i][2], { x: 1.95, y: y + 0.4, w: 6, h: 0.36, fontSize: 14, color: C.accent5, margin: 0, isTextBox: true });
  }
  s.addShape(pres.shapes.ROUNDED_RECTANGLE, { x: 8.3, y: 1.5, w: 4.4, h: 5.1, rectRadius: 0.15, fill: { color: C.text2 }, line: { color: C.text2, width: 0 } });
  s.addText("In breve", { x: 8.65, y: 1.7, w: 3.8, h: 0.45, fontSize: 18, bold: true, color: C.accent1, margin: 0, isTextBox: true });
  [[compact(ing.columns), "colonne indicizzate in " + fmt(ing.indexingSeconds / 60, 1) + " min"],
   ["100%", "risultati identici alla ground truth"],
   [fmt(ev.efficiency.latencyMicros.MergeList.median / 1000, 1) + " ms", "latenza mediana di MergeList"]]
    .forEach(([v, l], i) => {
      s.addText(v, { x: 8.65, y: 2.3 + i * 1.4, w: 3.8, h: 0.75, fontFace: THEME.headFontFace, fontSize: 34, bold: true, color: C.background1, margin: 0, isTextBox: true });
      s.addText(l, { x: 8.65, y: 3.03 + i * 1.4, w: 3.8, h: 0.4, fontSize: 13, color: C.accent4, margin: 0, isTextBox: true });
    });

  // ================================================================ Sezione dataset
  pres.addSection({ title: "Dataset" });
  s = pres.addSlide({ masterName: "SECTION", sectionTitle: "Dataset" });
  s.addText("Il dataset “tables”", { placeholder: "title" });
  s.addText("Wikitables estratte da DBpedia, una tabella JSON per riga (15 GB)", { placeholder: "body" });
  await iconCircle(s, fa.FaDatabase, 0.9, 2.85, 1.3);

  // ---------------------------------------------------------------- numeri chiave
  s = content("Il dataset in numeri", "Dataset");
  const stats = [
    [fmt(ds.tables), "tabelle"],
    [compact(ds.columns), "colonne"],
    [compact(ds.cells), "celle (righe dati)"],
    [pct(ds.nullCellRatio), "celle nulle"],
  ];
  stats.forEach(([v, l], i) => {
    const x = 0.6 + i * 3.1;
    s.addShape(pres.shapes.ROUNDED_RECTANGLE, { x, y: 1.5, w: 2.85, h: 1.9, rectRadius: 0.12, fill: { color: C.background2 }, line: { color: C.background2, width: 0 } });
    stat(s, x + 0.25, 1.7, 2.4, v, l, i === 3 ? C.accent3 : C.text2);
  });
  const means = [
    [fmt(ds.avgRowsPerTable, 1), "righe medie per tabella", `mediana ${sum.rowsPerTable.median}, max ${fmt(sum.rowsPerTable.max)}`],
    [fmt(ds.avgColumnsPerTable, 2), "colonne medie per tabella", `mediana ${sum.columnsPerTable.median}, max ${fmt(sum.columnsPerTable.max)}`],
    [fmt(ds.avgNullsPerTable, 1), "valori nulli medi per tabella", `${pct(ds.tablesWithNulls / ds.tables)} delle tabelle ha nulli`],
    [fmt(sum.distinctValuesPerColumn.mean, 1), "valori distinti medi per colonna", `mediana ${sum.distinctValuesPerColumn.median}, p99 ${sum.distinctValuesPerColumn.p99}`],
  ];
  means.forEach(([v, l, sub], i) => {
    const x = 0.6 + i * 3.1;
    stat(s, x + 0.25, 3.9, 2.6, v, l, C.accent2);
    s.addText(sub, { x: x + 0.25, y: 5.3, w: 2.6, h: 0.4, fontSize: 12, italic: true, color: C.accent5, margin: 0, isTextBox: true });
  });
  s.addText(`Parsing in streaming direttamente dal .tar.gz (1 GB compresso) in ${fmt(ds.elapsedSeconds / 60, 1)} minuti, memoria costante.`,
    { x: 0.6, y: 6.1, w: 12.1, h: 0.5, fontSize: 14, color: "1B1B1B", margin: 0, isTextBox: true });
  s.addNotes("Righe dati = righe non composte solo da celle di intestazione. Un valore è nullo se vuoto o segnaposto (-, n/a, ?, ...) dopo la normalizzazione.");

  // ---------------------------------------------------------------- righe
  const rowB = [[1, 1], [2, 2], [3, 3], [4, 4], [5, 5], [6, 6], [7, 7], [8, 8], [9, 9], [10, 10], [11, 20], [21, 50], [51, 100], [101, 500], [501, Infinity]];
  s = content("Quante righe hanno le tabelle?", "Dataset");
  barChart(s, rowB.map(label), bucketize(dist.rowsPerTable, rowB), { x: 0.5, y: 1.35, w: 8.4, h: 5.5, title: "Numero di tabelle per numero di righe dati", catTitle: "righe dati", fmt: "#,##0" });
  commentary(s, 9.2, 1.45, 3.55, 5.3, "Lettura", [
    `Mediana ${sum.rowsPerTable.median} righe, media ${fmt(ds.avgRowsPerTable, 1)}: distribuzione a coda lunga`,
    `Il 90% delle tabelle ha al più ${sum.rowsPerTable.p90} righe`,
    `Poche tabelle enormi (max ${fmt(sum.rowsPerTable.max)} righe)`,
    "Colonne piccole ⇒ overlap piccoli: molti pareggi da gestire in modo deterministico",
  ]);

  // ---------------------------------------------------------------- colonne
  const colB = [[2, 2], [3, 3], [4, 4], [5, 5], [6, 6], [7, 7], [8, 8], [9, 9], [10, 10], [11, 20], [21, Infinity]];
  s = content("Quante colonne hanno le tabelle?", "Dataset");
  barChart(s, colB.map(label), bucketize(dist.columnsPerTable, colB), { x: 0.5, y: 1.35, w: 8.4, h: 5.5, title: "Numero di tabelle per numero di colonne", catTitle: "colonne", color: HEX.amber });
  commentary(s, 9.2, 1.45, 3.55, 5.3, "Lettura", [
    `3 e 4 colonne coprono il ${pct((dist.columnsPerTable["3"] + dist.columnsPerTable["4"]) / ds.tables, 0)} delle tabelle`,
    `Tabelle strette: in media ${fmt(ds.avgColumnsPerTable, 1)} colonne, ognuna un insieme candidato`,
    `${pct(ds.columnsWithEmptyHeader / ds.columns, 1)} delle colonne non ha intestazione`,
    "Intestazioni su più righe unite (es. “City / Name”)",
  ]);

  // ---------------------------------------------------------------- valori distinti
  const dvB = [[0, 0], [1, 1], [2, 2], [3, 3], [4, 4], [5, 5], [6, 6], [7, 7], [8, 8], [9, 9], [10, 10], [11, 20], [21, 50], [51, 100], [101, Infinity]];
  s = content("Quanti valori distinti hanno le colonne?", "Dataset");
  barChart(s, dvB.map(label), bucketize(dist.distinctValuesPerColumn, dvB), { x: 0.5, y: 1.35, w: 8.4, h: 5.5, title: "Numero di colonne per numero di valori distinti (|X|)", catTitle: "valori distinti", color: HEX.coral });
  commentary(s, 9.2, 1.45, 3.55, 5.3, "Lettura", [
    `|X| mediano ${sum.distinctValuesPerColumn.median}, p99 ${sum.distinctValuesPerColumn.p99}: insiemi piccoli`,
    `${pct(dist.distinctValuesPerColumn["0"] / ds.columns, 1)} colonne vuote: non indicizzate`,
    `${pct(ds.uniqueColumns / ds.columns, 0)} colonne con tutti valori distinti (candidate chiave)`,
    `Unicità mediana ${sum.uniquenessPercentPerColumn.median}%`,
  ]);

  // ---------------------------------------------------------------- nulli e tipi
  s = content("Valori nulli e tipi di colonna", "Dataset");
  const nullB = [[0, 0], [1, 1], [2, 5], [6, 10], [11, 20], [21, 50], [51, Infinity]];
  barChart(s, nullB.map(label), bucketize(dist.nullsPerTable, nullB), { x: 0.5, y: 1.35, w: 6.3, h: 5.5, title: "Tabelle per numero di celle nulle", catTitle: "celle nulle per tabella", color: HEX.slate });
  const types = ds.columnTypes;
  const typeNames = { TEXT: "Testo", NUMERIC: "Numerico", DATE: "Data", EMPTY: "Vuota" };
  const tkeys = ["TEXT", "NUMERIC", "EMPTY", "DATE"];
  s.addChart(pres.charts.DOUGHNUT, [{ name: "tipi", labels: tkeys.map((k) => typeNames[k]), values: tkeys.map((k) => types[k]) }], {
    x: 7.0, y: 1.35, w: 5.8, h: 5.5, holeSize: 55, chartColors: [HEX.teal, HEX.amber, HEX.slate, HEX.coral],
    showTitle: true, title: "Tipo prevalente delle colonne", showLegend: true, legendPos: "b", legendFontFace: "+mn-lt", legendFontSize: 12, legendColor: "14213D",
    showPercent: true, showValue: false, dataLabelColor: "FFFFFF", dataLabelFontSize: 11, dataLabelFontFace: "+mn-lt",
    titleFontFace: "+mn-lt", titleFontSize: 13, titleColor: "14213D",
  });
  s.addNotes(`${fmt(dist.nullsPerTable["0"])} tabelle (${pct(dist.nullsPerTable["0"] / ds.tables, 0)}) non hanno nulli. Il tipo è euristico: maggioranza dei valori non nulli (numeri, date, testo).`);

  // ---------------------------------------------------------------- indice invertito
  s = content("L'indice invertito: chi paga il costo di MergeList", "Dataset");
  const plB = [[1, 1], [2, 2], [3, 5], [6, 10], [11, 100], [101, 1000], [1001, 10000], [10001, Infinity]];
  const plDist = ix.postingListLengthDistribution;
  barChart(s, plB.map(label), bucketize(plDist, plB), { x: 0.5, y: 1.35, w: 6.6, h: 4.0, title: "Token per lunghezza della posting list (f_x)", catTitle: "colonne che contengono il token", color: HEX.teal });
  [[compact(ix.distinctTokens), "token distinti |U|"], [compact(ix.totalPostings), "elementi nelle posting list"], [fmt(ix.avgPostingListLength, 2), "lunghezza media"]]
    .forEach(([v, l], i) => stat(s, 0.7 + i * 2.2, 5.45, 2.1, v, l, i === 2 ? C.accent3 : C.text2));
  const top = topTokens.slice(0, 10);
  const rows = [[{ text: "token più frequenti", options: { bold: true, color: "FFFFFF", fill: { color: HEX.ink } } }, { text: "f_x", options: { bold: true, color: "FFFFFF", fill: { color: HEX.ink }, align: "right" } }]]
    .concat(top.map(([t, f], i) => [{ text: t, options: { fill: { color: i % 2 ? "FFFFFF" : HEX.light } } }, { text: fmt(f), options: { align: "right", fill: { color: i % 2 ? "FFFFFF" : HEX.light } } }]));
  s.addTable(rows, { x: 7.6, y: 1.45, w: 5.1, colW: [3.5, 1.6], fontSize: 12, color: "1B1B1B", rowH: 0.36, border: { type: "none" }, fontFace: "Calibri" });
  s.addText(`Distribuzione Zipf: il ${pct(plDist["1"] / ix.distinctTokens, 0)} dei token compare in una sola colonna, ma pochi token (“turnout”, “majority”, numeri) hanno posting list di centinaia di migliaia di colonne.`,
    { x: 7.6, y: 5.6, w: 5.1, h: 1.2, fontSize: 13, italic: true, color: C.accent5, margin: 0, isTextBox: true });

  // ================================================================ Sezione sistema
  pres.addSection({ title: "Sistema" });
  s = pres.addSlide({ masterName: "SECTION", sectionTitle: "Sistema" });
  s.addText("Il sistema", { placeholder: "title" });
  s.addText("MergeList implementato sulle strutture di basso livello di Lucene", { placeholder: "body" });
  await iconCircle(s, fa.FaCogs, 0.9, 2.85, 1.3);

  // ---------------------------------------------------------------- architettura
  s = content("Architettura: componenti intercambiabili", "Sistema");
  const boxes = [
    [fa.FaFileImport, "TableSource", "JSON Mentor (.tar.gz)\nCSV / TSV · custom"],
    [fa.FaFilter, "ValueNormalizer", "NFKC, minuscolo, [1],\npunteggiatura, nulli"],
    [fa.FaLayerGroup, "ColumnIndexWriter", "1 documento = 1 colonna\n1 termine = 1 valore"],
    [fa.FaSearch, "JoinSearcher", "MergeList · Lucene\nBooleanQuery · BruteForce"],
  ];
  for (let i = 0; i < boxes.length; i++) {
    const x = 0.6 + i * 3.15;
    s.addShape(pres.shapes.ROUNDED_RECTANGLE, { x, y: 1.6, w: 2.75, h: 2.9, rectRadius: 0.15, fill: { color: C.background2 }, line: { color: C.background2, width: 0 } });
    await iconCircle(s, boxes[i][0], x + 0.95, 1.8, 0.85, C.text2, "#FCA311");
    s.addText(boxes[i][1], { x: x + 0.1, y: 2.8, w: 2.55, h: 0.45, fontSize: 17, bold: true, color: C.text2, align: "center", margin: 0, isTextBox: true });
    s.addText(boxes[i][2], { x: x + 0.15, y: 3.3, w: 2.45, h: 1.0, fontSize: 13, color: "1B1B1B", align: "center", margin: 0, isTextBox: true });
    if (i < boxes.length - 1) {
      s.addShape(pres.shapes.RIGHT_ARROW, { x: x + 2.8, y: 2.85, w: 0.3, h: 0.35, fill: { color: C.accent1 }, line: { color: C.accent1, width: 0 } });
    }
  }
  commentary(s, 0.6, 4.85, 12.1, 1.95, "Pensato per il riuso (facciata JoinableTableSearch)", [
    "Nuovo formato = implementare Stream<Table> stream(); nuova nozione di uguaglianza = una lambda",
    "Indice dinamico: upsert per tabella, delete, append, refresh() senza riaprire",
    "Query per valori, per colonna indicizzata (tabella esclusa) o da CSV — CLI: stats, index, search, eval, demo",
  ]);

  // ---------------------------------------------------------------- MergeList su Lucene
  s = content("MergeList sulle strutture di Lucene", "Sistema");
  const steps = [
    ["1", "Dizionario", "Per ogni token di Q: TermsEnum.seekExact(token) sul campo values"],
    ["2", "Posting list", "Se il token esiste: PostingsEnum letta per intero (solo docId, IndexOptions.DOCS)"],
    ["3", "set2count", "docId → contatore (array denso riutilizzato o HashMap); salta cancellati e tabella della query"],
    ["4", "Top-k", "Heap di dimensione k: overlap decrescente, a pari overlap docId crescente"],
  ];
  steps.forEach(([n, h, t], i) => {
    const y = 1.5 + i * 1.12;
    s.addShape(pres.shapes.OVAL, { x: 0.6, y, w: 0.75, h: 0.75, fill: { color: C.accent1 }, line: { color: C.accent1, width: 0 } });
    s.addText(n, { x: 0.6, y, w: 0.75, h: 0.75, fontSize: 22, bold: true, color: C.text2, align: "center", valign: "middle", margin: 0, isTextBox: true });
    s.addText(h, { x: 1.6, y: y - 0.02, w: 5.6, h: 0.4, fontSize: 18, bold: true, color: C.text2, margin: 0, isTextBox: true });
    s.addText(t, { x: 1.6, y: y + 0.38, w: 5.6, h: 0.6, fontSize: 13, color: "1B1B1B", margin: 0, valign: "top", isTextBox: true });
  });
  s.addShape(pres.shapes.ROUNDED_RECTANGLE, { x: 7.6, y: 1.5, w: 5.1, h: 2.35, rectRadius: 0.12, fill: { color: C.text2 }, line: { color: C.text2, width: 0 } });
  s.addText("Costo", { x: 7.9, y: 1.65, w: 4.5, h: 0.45, fontSize: 18, bold: true, color: C.accent1, margin: 0, isTextBox: true });
  s.addText("Σ L(fₓ)  per x ∈ Q ∩ U", { x: 7.9, y: 2.15, w: 4.5, h: 0.6, fontFace: "Cambria", fontSize: 26, color: "FFFFFF", margin: 0, isTextBox: true });
  s.addText("+ ordinamento dei candidati O(n log k)", { x: 7.9, y: 2.85, w: 4.5, h: 0.4, fontSize: 14, color: C.accent4, margin: 0, isTextBox: true });
  s.addText("Si paga la lunghezza delle posting list lette, non |Ω|", { x: 7.9, y: 3.3, w: 4.6, h: 0.4, fontSize: 13, italic: true, color: "FFFFFF", margin: 0, isTextBox: true });
  commentary(s, 7.6, 4.1, 5.1, 2.7, "Due baseline per confronto", [
    "LuceneBooleanQuery: SHOULD ConstantScore(values:x) per token ⇒ score = |Q ∩ X|",
    "BruteForce: confronta Q con ogni colonna in memoria (ground truth)",
  ]);
  s.addText("Esempio delle slide del corso riprodotto nei test: {Roma, La Spezia, Milano, Vienna} → X1 (3), X73 (3), X11 (2), X45 (2)",
    { x: 0.6, y: 6.15, w: 6.8, h: 0.65, fontSize: 13, italic: true, color: C.accent5, margin: 0, isTextBox: true });

  // ================================================================ Sfide
  s = content("Sfide tecniche e metodologiche", "Sistema");
  const challenges = [
    [fa.FaFileArchive, "15 GB di JSON", "Lettura in streaming dal .tar.gz con commons-compress: niente estrazione, memoria costante"],
    [fa.FaTable, "Ricostruire le tabelle", "Celle con coordinate: righe di intestazione multiple, celle mancanti, intestazioni di riga"],
    [fa.FaEquals, "Quando due valori sono uguali?", "Normalizzazione: NFKC, minuscolo, note [1], punteggiatura, segnaposto nulli"],
    [fa.FaExclamationTriangle, "Limiti di Lucene", "Termini ≤ 32 KB: valori > 1000 caratteri scartati; BooleanQuery con migliaia di clausole"],
    [fa.FaBalanceScale, "Pareggi e ground truth", "Ordine deterministico (overlap, docId) ⇒ risultati confrontabili in modo esatto"],
    [fa.FaFireAlt, "Token “pesanti”", `Posting list fino a ${fmt(topTokens[0][1])} colonne: set2count da centinaia di migliaia di voci, niente HashMap con boxing`],
  ];
  for (let i = 0; i < challenges.length; i++) {
    const col = i % 3, row = Math.floor(i / 3);
    const x = 0.6 + col * 4.1, y = 1.45 + row * 2.75;
    s.addShape(pres.shapes.ROUNDED_RECTANGLE, { x, y, w: 3.85, h: 2.5, rectRadius: 0.12, fill: { color: C.background2 }, line: { color: C.background2, width: 0 } });
    await iconCircle(s, challenges[i][0], x + 0.25, y + 0.25, 0.7);
    s.addText(challenges[i][1], { x: x + 1.1, y: y + 0.3, w: 2.6, h: 0.6, fontSize: 16, bold: true, color: C.text2, margin: 0, valign: "middle", isTextBox: true });
    s.addText(challenges[i][2], { x: x + 0.25, y: y + 1.1, w: 3.4, h: 1.25, fontSize: 13, color: "1B1B1B", margin: 0, valign: "top", isTextBox: true });
  }

  // ================================================================ Sezione valutazione
  pres.addSection({ title: "Valutazione" });
  s = pres.addSlide({ masterName: "SECTION", sectionTitle: "Valutazione" });
  s.addText("Valutazione sperimentale", { placeholder: "title" });
  s.addText(`${fmt(eff.queries)} colonne query campionate a caso (seed 42, |Q| ≥ 5), k = ${eff.k}`, { placeholder: "body" });
  await iconCircle(s, fa.FaFlask, 0.9, 2.85, 1.3);

  // ---------------------------------------------------------------- piano esperimenti
  s = content("Esperimenti: obiettivi e metriche", "Valutazione");
  const head = (t) => ({ text: t, options: { bold: true, color: "FFFFFF", fill: { color: HEX.ink } } });
  const plan = [
    [head("Esperimento"), head("Obiettivo"), head("Metriche"), head("Setup")],
    ["Correttezza", "MergeList restituisce esattamente i top-k", "exact match, overlap match, precision@k", `vs BruteForce su ${fmt(corrBrute.tables)} tabelle; vs Lucene su ${fmt(ds.tables)}`],
    ["Efficienza", "Tempo di risposta e da cosa dipende", "latenza p50/p90/p99, postings letti, candidati", "indice completo, 3 implementazioni, warm-up 100 query"],
    ["Scalabilità in k", "Impatto di k sul tempo", "latenza media al variare di k", "k ∈ {1, 5, 10, 50, 100}, 200 query"],
    ["Efficacia", "Qualità dei join trovati", "overlap@1, containment@1, Jaccard@1, header agreement", "top-10 di MergeList, tabella query esclusa"],
    ["Costruzione", "Costo dell'indicizzazione", "tempo, dimensione indice", `${fmt(ing.columns)} colonne`],
  ].map((r, i) => i === 0 ? r : r.map((c, j) => ({ text: c, options: { bold: j === 0, fill: { color: i % 2 ? HEX.light : "FFFFFF" } } })));
  s.addTable(plan, { x: 0.6, y: 1.45, w: 12.1, colW: [1.9, 3.3, 3.6, 3.3], fontSize: 13, color: "1B1B1B", rowH: 0.8, border: { type: "solid", pt: 0.5, color: "D5DBE5" }, valign: "middle", fontFace: "Calibri" });
  s.addText("Il campionamento esclude dai risultati la tabella da cui proviene la query (altrimenti il top-1 sarebbe sempre la colonna stessa).",
    { x: 0.6, y: 6.35, w: 12.1, h: 0.45, fontSize: 13, italic: true, color: C.accent5, margin: 0, isTextBox: true });

  // ---------------------------------------------------------------- correttezza
  s = content("Correttezza: risultati identici alla ground truth", "Valutazione");
  const bf = corrBrute.searchers.MergeList, fl = corrFull.searchers.MergeList;
  const cards = [
    [pct(bf.exactMatchRate, 0), "exact match vs BruteForce", `${fmt(corrBrute.queries)} query su ${fmt(corrBrute.tables)} tabelle (${fmt(corrBrute.columns)} colonne)`],
    [pct(fl.exactMatchRate, 0), "exact match vs Lucene BooleanQuery", `${fmt(corrFull.queries)} query sull'indice completo`],
    [fmt(bf.meanPrecisionAtK, 2), "precision@k media", "stessi overlap, stesso ordine, stessi pareggi"],
  ];
  cards.forEach(([v, l, sub], i) => {
    const x = 0.6 + i * 4.1;
    s.addShape(pres.shapes.ROUNDED_RECTANGLE, { x, y: 1.5, w: 3.85, h: 2.6, rectRadius: 0.12, fill: { color: i === 0 ? C.text2 : C.background2 }, line: { color: C.background2, width: 0 } });
    s.addText(v, { x: x + 0.3, y: 1.7, w: 3.3, h: 1.1, fontFace: THEME.headFontFace, fontSize: 54, bold: true, color: i === 0 ? C.accent1 : C.accent2, margin: 0, isTextBox: true });
    s.addText(l, { x: x + 0.3, y: 2.85, w: 3.3, h: 0.45, fontSize: 16, bold: true, color: i === 0 ? C.background1 : C.text2, margin: 0, isTextBox: true });
    s.addText(sub, { x: x + 0.3, y: 3.3, w: 3.3, h: 0.7, fontSize: 13, color: i === 0 ? C.accent4 : C.accent5, margin: 0, valign: "top", isTextBox: true });
  });
  commentary(s, 0.6, 4.4, 12.1, 2.4, "Test automatici (mvn verify)", [
    "107 test JUnit 5, copertura JaCoCo 100% di linee e branch (la build fallisce sotto il 100%)",
    "Piccolo insieme costruito ad hoc: esempio delle slide + mini data lake di città italiane (CSV/TSV)",
    "Test di equivalenza su 200 query casuali: MergeList = Lucene = BruteForce, anche con cancellazioni e più segmenti",
  ]);

  // ---------------------------------------------------------------- efficienza per |Q|
  const SER = [["MergeList", "MergeList (array)", HEX.teal], ["MergeList-HashMap", "MergeList (HashMap)", HEX.coral], ["LuceneBooleanQuery", "Lucene BooleanQuery", HEX.amber]];
  const lat = eff.latencyMicros;
  const lm = lat.MergeList, lh = lat["MergeList-HashMap"], ll = lat.LuceneBooleanQuery;
  s = content("Efficienza: latenza al crescere di |Q|", "Valutazione");
  const byQ = eff.latencyMicrosByQuerySize;
  const bLabels = Object.keys(byQ.MergeList);
  s.addChart(pres.charts.BAR, SER.map(([key, name]) => ({ name, labels: bLabels.map(qLabel), values: bLabels.map((b) => (byQ[key][b] ? byQ[key][b].mean : 0) / 1000) })), {
    x: 0.5, y: 1.35, w: 8.4, h: 5.5, barDir: "col", barGrouping: "clustered", chartColors: SER.map((x) => x[2]),
    showTitle: true, title: "Latenza media (ms) per fascia di |Q|", showLegend: true, legendPos: "t", legendFontFace: "+mn-lt", legendFontSize: 12, legendColor: "14213D",
    showValue: true, dataLabelPosition: "outEnd", dataLabelFormatCode: "0.0", valAxisLabelFormatCode: "0",
    catAxisTitle: "|Q| (valori distinti della colonna query)", showCatAxisTitle: true, catAxisTitleFontSize: 11, catAxisTitleColor: "5C677D",
    barGapWidthPct: 40, ...AXIS, dataLabelFontSize: 9,
  });
  commentary(s, 9.2, 1.45, 3.55, 5.3, "Lettura", [
    `Postings letti per query: mediana ${fmt(eff.postingsRead.median)}, p90 ${fmt(eff.postingsRead.p90)}`,
    "Le query piccole costano di più: contengono valori frequenti (numeri, “turnout”) con posting list enormi",
    "Il tempo dipende dai postings letti, non da |Ω| né da |Q|",
  ]);
  s.addNotes(`Latenze (µs) MergeList array p50 ${lm.median}, p90 ${lm.p90}, p99 ${lm.p99}; HashMap p50 ${lh.median}, p90 ${lh.p90}; Lucene p50 ${ll.median}, p90 ${ll.p90}.`);

  // ---------------------------------------------------------------- set2count + percentili
  s = content("Efficienza: il peso dell'implementazione di set2count", "Valutazione");
  const pLabels = ["p50", "p90", "p99", "media"];
  const pv = (h) => [h.median, h.p90, h.p99, h.mean].map((v) => v / 1000);
  s.addChart(pres.charts.BAR, SER.map(([key, name]) => ({ name, labels: pLabels, values: pv(lat[key]) })), {
    x: 0.5, y: 1.35, w: 6.6, h: 5.4, barDir: "col", barGrouping: "clustered", chartColors: SER.map((x) => x[2]),
    showTitle: true, title: `Latenza (ms) su ${fmt(eff.queries)} query, k = ${eff.k}`, showLegend: true, legendPos: "t", legendFontFace: "+mn-lt", legendFontSize: 12, legendColor: "14213D",
    showValue: true, dataLabelPosition: "outEnd", dataLabelFormatCode: "0.0", valAxisLabelFormatCode: "0",
    barGapWidthPct: 40, ...AXIS, dataLabelFontSize: 9,
  });
  const ks = Object.keys(ev.latencyVsK.MergeList);
  const kFlat = (key) => `${fmt(ev.latencyVsK[key][ks[0]].mean / 1000, 1)} → ${fmt(ev.latencyVsK[key][ks[ks.length - 1]].mean / 1000, 1)} ms`;
  commentary(s, 7.4, 1.45, 5.3, 5.3, "Lettura", [
    `HashMap<Integer,int[]>: boxing e un oggetto per candidato (fino a ${fmt(eff.candidates.max)}) ⇒ media ${fmt(lh.mean / 1000, 1)} ms`,
    `Array denso riutilizzato + lista dei toccati: media ${fmt(lm.mean / 1000, 1)} ms (${fmt(lh.mean / lm.mean, 1)}× più veloce), stessi risultati`,
    `Lucene BooleanQuery: media ${fmt(ll.mean / 1000, 1)} ms — scoring document-at-a-time ottimizzato a blocchi`,
    `k da ${ks[0]} a ${ks[ks.length - 1]}: MergeList ${kFlat("MergeList")}; k pesa solo sull'heap finale`,
    `Indice: ${fmt(ing.columns)} colonne in ${fmt(ing.indexingSeconds / 60, 1)} min, ${fmt(ing.indexBytes / 1e6, 0)} MB`,
  ]);

  // ---------------------------------------------------------------- efficacia
  s = content("Efficacia: quanto sono buoni i join trovati?", "Valutazione");
  const cDist = effq.containmentPercentAt1Distribution;
  const cB = [[0, 19], [20, 39], [40, 59], [60, 79], [80, 99], [100, 100]];
  const cLabels = ["0-19%", "20-39%", "40-59%", "60-79%", "80-99%", "100%"];
  barChart(s, cLabels, bucketize(cDist, cB), { x: 0.5, y: 1.35, w: 6.4, h: 5.4, title: "Query per containment del top-1  (|Q ∩ X| / |Q|)", catTitle: "containment@1", color: HEX.teal });
  const eStats = [
    [pct(effq.queriesWithResults, 1), "query con almeno un candidato"],
    [pct(effq.containmentAt1GE50, 1), "top-1 con containment ≥ 50%"],
    [pct(effq.containmentAt1Eq100, 1), "top-1 che contiene tutta Q"],
    [pct(effq.headerAgreementAt1, 1), "top-1 con la stessa intestazione"],
  ];
  eStats.forEach(([v, l], i) => {
    const x = 7.3 + (i % 2) * 2.75, y = 1.5 + Math.floor(i / 2) * 1.75;
    s.addShape(pres.shapes.ROUNDED_RECTANGLE, { x, y, w: 2.55, h: 1.55, rectRadius: 0.12, fill: { color: C.background2 }, line: { color: C.background2, width: 0 } });
    s.addText(v, { x: x + 0.2, y: y + 0.15, w: 2.2, h: 0.75, fontFace: THEME.headFontFace, fontSize: 30, bold: true, color: i === 3 ? C.accent3 : C.accent2, margin: 0, isTextBox: true });
    s.addText(l, { x: x + 0.2, y: y + 0.9, w: 2.2, h: 0.55, fontSize: 12, color: C.text2, margin: 0, valign: "top", isTextBox: true });
  });
  s.addText(`Overlap@1 mediano ${effq.overlapAt1.median} su |Q| mediano ${eff.querySize.median}. L'overlap misura la joinabilità sintattica: l'accordo delle intestazioni (${pct(effq.headerAgreementAt1, 0)} su ${fmt(effq.headerComparableQueries)} query confrontabili) è un indizio di pertinenza semantica.`,
    { x: 7.3, y: 5.1, w: 5.4, h: 1.65, fontSize: 13, italic: true, color: C.accent5, margin: 0, valign: "top", isTextBox: true });

  // ================================================================ Demo
  pres.addSection({ title: "Demo e conclusioni" });
  s = content("Demo live", "Demo e conclusioni");
  s.addShape(pres.shapes.ROUNDED_RECTANGLE, { x: 0.6, y: 1.45, w: 7.2, h: 4.6, rectRadius: 0.12, fill: { color: "0B132B" }, line: { color: "0B132B", width: 0 } });
  const term = [
    ["$ scripts/jts.sh demo --index index", HEX.amber],
    [`Indice aperto: ${fmt(ing.columns)} colonne.`, "B8C1D1"],
    ["jts> values Roma | Milano | Napoli | Torino | Firenze | Bologna | Genova", "FFFFFF"],
    ["|Q| = 7, postings letti = 1.571, candidati = 1.169", "8ECAE6"],
    ["1  overlap 6  Native name   Icelandic_exonyms#1", "B8C1D1"],
    ["2  overlap 4  Co-Owner      Italian_football_transfers_2010#2", "B8C1D1"],
    ["jts> use 1", "FFFFFF"],
    ["|Q| = 267, postings letti = 44.970, candidati = 20.437", "8ECAE6"],
    ["1  overlap 53  Capital  List_of_countries_by_national_capital#0", "B8C1D1"],
    ["3  overlap 51  City     List_of_national_capitals#0", "B8C1D1"],
    ["jts> sample   ·   algo lucene   ·   k 5   ·   quit", "FFFFFF"],
  ];
  s.addText(term.map(([t, c], i) => ({ text: t, options: { color: c, breakLine: i < term.length - 1 } })),
    { x: 0.85, y: 1.7, w: 6.8, h: 4.2, fontFace: "Courier New", fontSize: 12, valign: "top", margin: 0, paraSpaceAfter: 4, isTextBox: true });
  s.addText("Comandi: values · sample · use <n> · column <id> · k <n> · algo mergelist|lucene · quit",
    { x: 0.6, y: 6.25, w: 7.2, h: 0.45, fontSize: 13, italic: true, color: C.accent5, margin: 0, isTextBox: true });
  commentary(s, 8.1, 1.45, 4.6, 5.3, "Cosa mostriamo", [
    "Ricerca per valori digitati a mano: città italiane → esonimi islandesi",
    "use n: il risultato n diventa la nuova query → liste di capitali del mondo",
    "sample: una colonna casuale del dataset usata come query",
    "Confronto immediato MergeList vs Lucene sullo stesso input",
    "Statistiche di costo di ogni query: token trovati, postings letti, candidati, ms",
  ]);

  // ================================================================ Conclusioni
  s = pres.addSlide({ masterName: "TITLE", sectionTitle: "Demo e conclusioni" });
  s.addText("Conclusioni", { placeholder: "title" });
  s.addText([
    { text: `MergeList su Lucene: corretto al 100% e con latenza mediana di ${fmt(lm.median / 1000, 1)} ms su ${fmt(ing.columns)} colonne`, options: { bullet: true, breakLine: true } },
    { text: "Il costo è dominato dai token frequenti (Zipf): la direzione naturale sono filtri prefix/position e JOSIE", options: { bullet: true, breakLine: true } },
    { text: "Libreria riusabile: sorgenti, normalizzazione e algoritmo intercambiabili · github.com/Alessio-Pecilli/IDD-5", options: { bullet: true } },
  ], { placeholder: "body", color: "FFFFFF", fontSize: 18, paraSpaceAfter: 8 });
  await iconCircle(s, fa.FaCheck, 0.8, 0.8, 1.1);

  const out = path.join(__dirname, "Homework5-JoinableTableSearch.pptx");
  await pres.writeFile({ fileName: out });
  await applyTheme(out, THEME);
  console.log("Scritto " + out);
})();
