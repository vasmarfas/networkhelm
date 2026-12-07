// the stylesheet of xterm.js comes to the page as text, which the console puts into a style element
config.module.rules.push({ test: /\.css$/, type: 'asset/source' });
