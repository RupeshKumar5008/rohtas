module.exports = ({ config }) => ({
  ...config,
  extra: { ...config.extra, eas: { ...config.extra?.eas, projectId: process.env.EXPO_PUBLIC_EAS_PROJECT_ID || config.extra?.eas?.projectId } },
  plugins: [...(config.plugins || []), 'expo-notifications'],
  android: {
    ...config.android,
    // Set APP_ALLOW_HTTP=true only for a trusted local development network.
    usesCleartextTraffic: process.env.APP_ALLOW_HTTP === 'true',
  },
});
