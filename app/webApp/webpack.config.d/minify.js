if (config.mode === 'production' && config.entry.main.some(file => file.endsWith('.js'))) {
    const MinimizerPlugin = require('minimizer-webpack-plugin');
    config.optimization = {
        ...config.optimization,
        minimizer: [new MinimizerPlugin({ parallel: false })]
    };
}
