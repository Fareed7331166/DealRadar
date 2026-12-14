package com.dealradar.server

// The engine's persistence moved to :core, because the app's "no server" mode (docs/NO_SERVER.md) uses the same classes with
// Firestore over REST as the store. These aliases keep this module's code and tests unchanged.
typealias DocStore = com.dealradar.data.remote.DocStore
typealias InMemoryDocStore = com.dealradar.data.remote.InMemoryDocStore
typealias PersistentEngine = com.dealradar.data.remote.PersistentEngine
