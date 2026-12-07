package com.example.magnetometer;

import java.io.Serializable;

public class ScanDataModel implements Serializable {

    public int width;
    public int height;
    public String scanType;
    public String scanMode;
    public float[][] gridData;

    public ScanDataModel() {
    }

    public ScanDataModel(int width, int height, String scanType, String scanMode, float[][] gridData) {
        this.width = width;
        this.height = height;
        this.scanType = scanType;
        this.scanMode = scanMode;
        this.gridData = gridData;
    }
}