// The randomized UI tests keep the page busy for a while, which is not a hang.
config.set({ client: { mocha: { timeout: 60000 } }, pingTimeout: 60000, browserDisconnectTimeout: 60000, browserNoActivityTimeout: 120000 });
