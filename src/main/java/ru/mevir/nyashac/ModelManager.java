package ru.mevir.nyashac;

import org.bukkit.entity.Player;
import ru.mevir.nyashac.data.CheckType;

public class ModelManager {
    public String getActiveModelName() { return "none"; }
    public boolean isModelLoaded() { return false; }
    public boolean isTraining() { return false; }
    public boolean isTraining(boolean isPro, CheckType type) { return false; }
    public void trainAsync(String targetModel, CheckType filterType, java.util.function.Consumer<String> callback) {}
    public boolean stopTraining(Object tier, Object filterType) { return false; }
    public void setActiveModel(Object models) {}
    public void loadModels() {}
    public BaseNeuralModel getModel(boolean isPro, CheckType type) { return null; }
}