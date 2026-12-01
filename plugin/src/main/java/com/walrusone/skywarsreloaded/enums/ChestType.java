package com.walrusone.skywarsreloaded.enums;

public enum ChestType {
    BASIC("basicchest.yml"),
    BASICCENTER("basiccenterchest.yml"),
    OP("opchest.yml"),
    OPCENTER("opcenterchest.yml"),
    NORMAL("chest.yml"),
    NORMALCENTER("centerchest.yml"),
    CRATE("crates.yml");

    private final String fileName;

    ChestType(String fileName) {
        this.fileName = fileName;
    }

    public String getFileName() {
        return fileName;
    }
}
