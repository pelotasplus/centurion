// Development server only: serves the git-ignored game-data/, so the app starts without asking.
// Never part of the distribution.
if (config.devServer) {
    const path = require("path");
    config.devServer.static = [].concat(config.devServer.static || [], {
        directory: path.resolve(__dirname, "../../../../game-data"),
        publicPath: "/game-data",
    });
}
