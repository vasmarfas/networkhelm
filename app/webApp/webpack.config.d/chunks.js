// the wasm and the JS builds put their chunks into one folder, where a number of one build named another file of the other: a name by the
// hash of the content keeps them apart
config.output.chunkFilename = '[contenthash].js';
