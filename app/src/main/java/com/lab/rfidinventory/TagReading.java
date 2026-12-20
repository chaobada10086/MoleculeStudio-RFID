package com.lab.rfidinventory;

public final class TagReading {
    public final String epc;
    public final int rssi;
    public final int readCount;

    public TagReading(String epc, int rssi, int readCount) {
        this.epc = epc;
        this.rssi = rssi;
        this.readCount = readCount;
    }

    @Override
    public String toString() {
        return epc + "  RSSI " + rssi + " dBm  \u00d7" + readCount;
    }
}
