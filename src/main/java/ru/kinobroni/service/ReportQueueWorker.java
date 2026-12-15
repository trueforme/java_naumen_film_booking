package ru.kinobroni.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

/** Периодически запускает обработку следующего задания очереди отчётов. */
@Configuration(proxyBeanMethods = false)
@EnableScheduling
@ConditionalOnProperty(name = "reports.worker.enabled", matchIfMissing = true)
public class ReportQueueWorker {

    private static final Logger LOG = LoggerFactory.getLogger(ReportQueueWorker.class);

    private final ReportGenerationService generation;

    public ReportQueueWorker(ReportGenerationService generation) {
        this.generation = generation;
    }

    @Scheduled(fixedDelayString = "${reports.worker.poll-delay:1s}")
    void poll() {
        try {
            generation.failAbandoned();
            generation.claimNext().ifPresent(this::generate);
        } catch (RuntimeException error) {
            LOG.warn("Не удалось обработать очередь CSV-отчётов: {}", error.getClass().getName());
        }
    }

    private void generate(long id) {
        try {
            generation.generate(id);
        } catch (RuntimeException error) {
            LOG.warn("Не удалось сформировать CSV-отчёт {}: {}", id, error.getClass().getName());
            generation.fail(id);
        }
    }
}
