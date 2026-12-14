package ru.kinobroni.service.dto;

public record ReportFile(String filename, byte[] content) {

    public ReportFile {
        content = content.clone();
    }

    @Override
    public byte[] content() {
        return content.clone();
    }
}
