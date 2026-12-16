package ru.kinobroni.service.dto;

/**
 * Готовый файл отчёта с безопасной копией его содержимого.
 *
 * @param filename имя файла
 * @param content содержимое файла
 */
public record ReportFile(String filename, byte[] content) {

    public ReportFile {
        content = content.clone();
    }

    @Override
    public byte[] content() {
        return content.clone();
    }
}
