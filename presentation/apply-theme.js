// Scrive la palette del tema nel file .pptx generato da pptxgenjs (che usa sempre la palette
// di Office): sostituisce <a:clrScheme> in ppt/theme/theme1.xml e corregge crossesAt="autoZero".
const fs = require("fs");
const JSZip = require(require.resolve("jszip", { paths: [require.resolve("pptxgenjs")] }));

const ORDER = ["dk1", "lt1", "dk2", "lt2", "accent1", "accent2", "accent3", "accent4", "accent5", "accent6", "hlink", "folHlink"];
const esc = (s) => s.replace(/&/g, "&amp;").replace(/</g, "&lt;").replace(/>/g, "&gt;").replace(/"/g, "&quot;");

async function applyTheme(file, theme) {
  for (const k of ORDER) {
    if (!/^[0-9A-Fa-f]{6}$/.test(theme.colors[k] || "")) throw new Error(`Colore ${k} non valido`);
  }
  const zip = await JSZip.loadAsync(fs.readFileSync(file), { createFolders: false });
  const themePath = "ppt/theme/theme1.xml";
  let xml = await zip.file(themePath).async("string");
  const scheme = `<a:clrScheme name="${esc(theme.name)}">` + ORDER.map((k) => {
    const v = theme.colors[k].toUpperCase();
    return `<a:${k}><a:srgbClr val="${v}"/></a:${k}>`;
  }).join("") + "</a:clrScheme>";
  xml = xml.replace(/<a:clrScheme[\s\S]*?<\/a:clrScheme>/, scheme);
  xml = xml.replace(/<a:theme([^>]*?)name="[^"]*"/, `<a:theme$1name="${esc(theme.name)}"`);
  zip.file(themePath, xml);
  for (const name of Object.keys(zip.files).filter((n) => /^ppt\/charts\/chart\d+\.xml$/.test(n))) {
    const c = await zip.file(name).async("string");
    zip.file(name, c.replace(/<c:crossesAt val="autoZero"\/>/g, '<c:crosses val="autoZero"/>'));
  }
  // nuovo archivio senza voci di cartella (alcuni servizi cloud non aprono pptx che le contengono)
  const out = new JSZip();
  for (const [n, entry] of Object.entries(zip.files)) {
    if (!entry.dir) out.file(n, await entry.async("uint8array"), { createFolders: false });
  }
  fs.writeFileSync(file, await out.generateAsync({ type: "nodebuffer", compression: "DEFLATE" }));
}

module.exports = { applyTheme };
