package com.example.core.privileged;

import java.util.List;

interface IAeFileService {
    void destroy() = 16777114;

    int getUid() = 1;
    List<String> listDirectory(String path) = 2;
    boolean exists(String path) = 3;
    boolean isDirectory(String path) = 4;
    boolean mkdirs(String path) = 5;
    boolean createNewFile(String path) = 6;
    boolean renameTo(String srcPath, String dstPath) = 7;
    boolean deleteRecursive(String path) = 8;
    boolean copyRecursive(String srcPath, String dstPath) = 9;
    long getFileLength(String path) = 10;
    byte[] readFileChunk(String path, long offset, int maxBytes) = 11;
    boolean writeFileChunk(String path, in byte[] data, boolean append) = 12;
}
