package com.cwnupaa.backend.service;

import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.*;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.jdbc.datasource.*;
import org.springframework.transaction.*;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import org.springframework.transaction.support.TransactionTemplate;
import javax.sql.DataSource;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import static org.mockito.Mockito.*;

class RatingRefreshListenerTests {
    @Test void committedChangesRefreshButRolledBackChangesDoNot() throws Exception {
        try(var context=new AnnotationConfigApplicationContext()) {
            var ratings=mock(RatingService.class);
            context.getBeanFactory().registerSingleton("ratings",ratings);
            context.register(Config.class);context.refresh();
            var tx=new TransactionTemplate(context.getBean(PlatformTransactionManager.class));
            var executor=context.getBean(ExecutorService.class);
            // A barrier on the sole async worker observes every refresh enqueued by the preceding step.
            tx.executeWithoutResult(status->{context.publishEvent(new RatingRefreshRequested());verifyNoInteractions(ratings);});
            executor.submit(() -> {}).get(2, TimeUnit.SECONDS);
            verify(ratings).refreshAllRatings();clearInvocations(ratings);
            tx.executeWithoutResult(status->{context.publishEvent(new RatingRefreshRequested());status.setRollbackOnly();});
            executor.submit(() -> {}).get(2, TimeUnit.SECONDS);
            verifyNoInteractions(ratings);
            context.publishEvent(new RatingRefreshRequested());
            executor.submit(() -> {}).get(2, TimeUnit.SECONDS);
            verify(ratings).refreshAllRatings();
        }
    }
    @Configuration @EnableAsync @EnableTransactionManagement static class Config {
        @Bean(destroyMethod="shutdown") ExecutorService taskExecutor(){return Executors.newSingleThreadExecutor();}
        @Bean DataSource source(){return new DriverManagerDataSource("jdbc:h2:mem:refresh_events","sa","");}
        @Bean PlatformTransactionManager transactions(DataSource ds){return new DataSourceTransactionManager(ds);}
        @Bean RatingRefreshListener listener(RatingService ratings){return new RatingRefreshListener(ratings);}
    }
}
