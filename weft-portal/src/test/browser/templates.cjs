// Writes the documents of the website's templates to a file, for `./gradlew :playground:templatePictures`.
const fs = require("node:fs"), path = require("node:path");
const code = fs.readFileSync(path.resolve(__dirname, "../../main/resources/weft-portal/templates.js"), "utf8");
const { all, documentOf } = new Function(code + "; return weftTemplates();")();
fs.writeFileSync(process.argv[2], JSON.stringify(all.map((t) => documentOf(t))));
