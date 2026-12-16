package ru.kinobroni.service;

import ru.kinobroni.domain.ReportStatus;

/** Сообщает, что файл отчёта ещё нельзя скачать из-за его текущего состояния. */
public class ReportNotReadyException extends IllegalStateException {

    public ReportNotReadyException(long reportId, ReportStatus status) {
        super(
                switch (status) {
                    case PENDING -> "Отчёт " + reportId + " ещё в очереди";
                    case PROCESSING -> "Отчёт " + reportId + " ещё формируется";
                    case FAILED -> "Не удалось сформировать отчёт " + reportId;
                    case READY -> "CSV отчёта " + reportId + " недоступен";
                });
    }
}
