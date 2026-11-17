package dev.counterproof.app.subscription.revenuecat

import dev.counterproof.app.subscription.api.SubscriptionProvider
import dev.counterproof.app.subscription.api.SubscriptionProviderFactory
import dev.counterproof.app.subscription.api.SubscriptionProviderUi

internal actual val subscriptionProviderFactory: SubscriptionProviderFactory
    get() =
        object : SubscriptionProviderFactory {
            override fun createProvider(): SubscriptionProvider = RevenueCatSubscriptionProvider()

            override fun createProviderUi(): SubscriptionProviderUi = RevenueCatSubscriptionProviderUi()
        }
