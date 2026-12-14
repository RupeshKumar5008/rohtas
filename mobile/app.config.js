module.exports = ({ config }) => ({
  ...config,
  android: {
    ...config.android,
    // Set APP_ALLOW_HTTP=true only for a trusted local development network.
    usesCleartextTraffic: process.env.APP_ALLOW_HTTP === 'true',
  },
});
