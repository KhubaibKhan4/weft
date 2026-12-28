// Webpack writes the full path of a module on this computer wherever it says `import.meta.url`. The page does not need the real one.
const webpack = require("webpack");
config.plugins.push(new webpack.DefinePlugin({ "import.meta.url": JSON.stringify("file:///weft/module.mjs") }));
