package com.qms.module.dms.written;

import org.springframework.web.multipart.MultipartFile;

import java.io.*;
import java.nio.file.Files;

/** A PDF made here, in the form uploads have. */
record PdfFile(String name, byte[] bytes) implements MultipartFile {
    @Override public String getName() { return "file"; }
    @Override public String getOriginalFilename() { return name; }
    @Override public String getContentType() { return "application/pdf"; }
    @Override public boolean isEmpty() { return bytes.length == 0; }
    @Override public long getSize() { return bytes.length; }
    @Override public byte[] getBytes() { return bytes; }
    @Override public InputStream getInputStream() { return new ByteArrayInputStream(bytes); }
    @Override public void transferTo(File to) throws IOException { Files.write(to.toPath(), bytes); }
}
