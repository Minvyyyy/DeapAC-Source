package ru.mevir.nyashac;

public class BaseNeuralModel {
    public boolean isTrained() { return false; }
    public double getLastLoss() { return 0.0; }
    public double getLastAcc() { return 0.0; }
}