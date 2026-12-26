package com.curiosityengine.api;

import org.springframework.boot.transaction.autoconfigure.TransactionManagerCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.transaction.support.AbstractPlatformTransactionManager;

@Configuration(proxyBeanMethods = false)
class DatabaseConfiguration {

    /**
     * A method marked {@link ReadsOneGraph} that is called inside a weaker transaction would join it, and Spring would
     * drop the stronger isolation without a word. With this check it fails instead.
     */
    @Bean
    TransactionManagerCustomizer<AbstractPlatformTransactionManager> refusesAWeakerOuterTransaction() {
        return manager -> manager.setValidateExistingTransaction(true);
    }
}
