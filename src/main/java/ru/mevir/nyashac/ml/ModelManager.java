package ru.mevir.nyashac.ml;

import ru.mevir.nyashac.NyashAC;
import ru.mevir.nyashac.data.CheckType;
import ru.mevir.nyashac.data.DataManager;

import java.io.File;
import java.io.IOException;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

public class ModelManager {

    private final NyashAC plugin;
    private final DataManager dataManager;

    private final Map<CheckType, BaseNeuralModel> miniCategoryModels = new ConcurrentHashMap<>();
    private final Map<CheckType, BaseNeuralModel> proCategoryModels = new ConcurrentHashMap<>();

    private volatile String activeTier = "Mini";
    private final Set<String> activeTrainings = ConcurrentHashMap.newKeySet();
    private final Set<String> stopRequested = ConcurrentHashMap.newKeySet();

    public ModelManager(NyashAC plugin, DataManager dataManager) {
        this.plugin = plugin;
        this.dataManager = dataManager;
    }

    public void loadModels() {
        File dataFolder = plugin.getDataFolder();
        if (!dataFolder.exists()) {
            dataFolder.mkdirs();
        }

        for (CheckType ct : CheckType.values()) {
            loadCategoryModel(ct, false, dataFolder);
            loadCategoryModel(ct, true, dataFolder);
        }

        String configuredModel = plugin.getConfig().getString("active-model", "Mini");
        setActiveModel(configuredModel);
    }

    private void loadCategoryModel(CheckType type, boolean isPro, File dataFolder) {
        String suffix = "_" + type.name().toLowerCase();
        String tierPrefix = isPro ? "model_pro" : "model_mini";

        java.util.List<File> candidates = new java.util.ArrayList<>();
        candidates.add(new File(dataFolder, tierPrefix + suffix + ".dat"));
        if (isPro) {

            candidates.add(new File(dataFolder, "model_mas" + suffix + ".dat"));
        }
        if (type == CheckType.AIM) {
            candidates.add(new File(dataFolder, tierPrefix + ".dat"));
            if (isPro) candidates.add(new File(dataFolder, "model_mas.dat"));
            else candidates.add(new File(dataFolder, "model.dat"));
        }
        if (isPro) {

            candidates.add(new File(dataFolder, "model_mini" + suffix + ".dat"));
            if (type == CheckType.AIM) candidates.add(new File(dataFolder, "model_mini.dat"));
        }

        boolean anyFile = false;
        for (File file : candidates) {
            if (!file.exists()) continue;
            anyFile = true;
            try {
                BaseNeuralModel m = MiniModel.load(file);
                if (!m.isTrained()) {
                    plugin.getLogger().warning(String.format(
                            "%s %s model in %s is not trained — обучите: /dac learn %s %s",
                            isPro ? "Pro" : "Mini", type.getDisplayName(), file.getName(),
                            isPro ? "Pro" : "Mini", type.getDisplayName().toLowerCase()));
                    continue;
                }
                if (isPro) proCategoryModels.put(type, m);
                else miniCategoryModels.put(type, m);
                plugin.getLogger().info(String.format("Loaded %s model for %s from %s",
                        isPro ? "Pro" : "Mini", type.getDisplayName(), file.getName()));
                return;
            } catch (Exception e) {
                plugin.getLogger().warning(String.format(
                        "Could not load %s %s model from %s (%s). Если файл от старой версии — переобучите: /dac learn %s",
                        isPro ? "Pro" : "Mini", type.getDisplayName(), file.getName(), e.getMessage(),
                        isPro ? "Pro" : "Mini"));
            }
        }
        if (!anyFile) {

            return;
        }
    }

    public boolean setActiveModel(String modelName) {
        if ("Both".equalsIgnoreCase(modelName) || "Dual".equalsIgnoreCase(modelName)) {
            if (!ru.mevir.nyashac.security.LicenseGuard.isProAllowed()) {
                plugin.getLogger().warning("Subscription tier 'Mini' does not allow 'Both' models! Reverting to Mini.");
                activeTier = "Mini";
                return false;
            }
            activeTier = "Both";
            return true;
        }
        if ("Pro".equalsIgnoreCase(modelName) || "MaS".equalsIgnoreCase(modelName)) {
            if (!ru.mevir.nyashac.security.LicenseGuard.isProAllowed()) {
                plugin.getLogger().warning("Subscription tier 'Mini' does not allow 'Pro' model! Reverting to Mini.");
                activeTier = "Mini";
                return false;
            }
            activeTier = "Pro";
            return true;
        }
        activeTier = "Mini";
        return true;
    }

    public String getActiveModelName() {
        return activeTier;
    }

    public BaseNeuralModel getActiveModel() {
        return getModel("Pro".equalsIgnoreCase(activeTier), CheckType.AIM);
    }

    public BaseNeuralModel getModel(boolean isPro, CheckType type) {
        if (type == null) type = CheckType.AIM;
        return isPro ? proCategoryModels.get(type) : miniCategoryModels.get(type);
    }

    public MiniModel getMiniModel() {
        BaseNeuralModel m = miniCategoryModels.get(CheckType.AIM);
        return (m instanceof MiniModel mm) ? mm : new MiniModel();
    }

    public ProModel getProModel() {
        BaseNeuralModel m = proCategoryModels.get(CheckType.AIM);
        return (m instanceof ProModel pm) ? pm : new ProModel();
    }

    public boolean isModelLoaded() {
        if ("Both".equalsIgnoreCase(activeTier) || "Dual".equalsIgnoreCase(activeTier)) {
            for (BaseNeuralModel m : miniCategoryModels.values()) {
                if (m != null && m.isTrained()) return true;
            }
            for (BaseNeuralModel m : proCategoryModels.values()) {
                if (m != null && m.isTrained()) return true;
            }
            return false;
        }
        Map<CheckType, BaseNeuralModel> map = "Pro".equalsIgnoreCase(activeTier) ? proCategoryModels : miniCategoryModels;
        for (BaseNeuralModel m : map.values()) {
            if (m != null && m.isTrained()) return true;
        }
        return false;
    }

    public boolean isCategoryTrained(CheckType type) {
        if (type == null) type = CheckType.AIM;
        if ("Both".equalsIgnoreCase(activeTier) || "Dual".equalsIgnoreCase(activeTier)) {
            boolean miniT = miniCategoryModels.get(type) != null && miniCategoryModels.get(type).isTrained();
            boolean proT = proCategoryModels.get(type) != null && proCategoryModels.get(type).isTrained();
            return miniT || proT;
        }
        boolean isPro = "Pro".equalsIgnoreCase(activeTier);
        BaseNeuralModel m = isPro ? proCategoryModels.get(type) : miniCategoryModels.get(type);
        return m != null && m.isTrained();
    }

    public boolean isCategoryTrained(boolean isPro, CheckType type) {
        BaseNeuralModel m = isPro ? proCategoryModels.get(type) : miniCategoryModels.get(type);
        return m != null && m.isTrained();
    }

    public boolean isTraining() {
        return !activeTrainings.isEmpty();
    }

    public boolean isTraining(boolean isPro, CheckType type) {
        String key = (isPro ? "pro_" : "mini_") + type.name().toLowerCase();
        return activeTrainings.contains(key);
    }

    public Set<String> getActiveTrainings() {
        return java.util.Collections.unmodifiableSet(activeTrainings);
    }

    public boolean stopTraining(String tierFilter, CheckType typeFilter) {
        boolean stoppedAny = false;
        for (String taskKey : activeTrainings) {
            boolean matchesTier = (tierFilter == null || tierFilter.equalsIgnoreCase("all")
                    || ((tierFilter.equalsIgnoreCase("pro") || tierFilter.equalsIgnoreCase("mas")) && taskKey.startsWith("pro_"))
                    || (tierFilter.equalsIgnoreCase("mini") && taskKey.startsWith("mini_")));

            boolean matchesType = (typeFilter == null || taskKey.endsWith("_" + typeFilter.name().toLowerCase()));

            if (matchesTier && matchesType) {
                stopRequested.add(taskKey);
                stoppedAny = true;
            }
        }
        return stoppedAny;
    }

    public double predict(double[] features) {
        return predict(features, CheckType.AIM);
    }

    public double predict(double[] features, CheckType type) {
        return predict(features, null, type);
    }

    public record DualPrediction(double miniProb, double proProb, double ensembleProb, String modelTag) {}

    public DualPrediction predictDetailed(double[] features, double[][] seq, CheckType type) {
        if (features == null || type == null) return new DualPrediction(-1, -1, -1, activeTier);

        BaseNeuralModel miniM = miniCategoryModels.get(type);
        BaseNeuralModel proM = proCategoryModels.get(type);

        double pMini = (miniM != null && miniM.isTrained()) ? miniM.predictSequence(seq, features) : -1;
        double pPro = (proM != null && proM.isTrained()) ? proM.predictSequence(seq, features) : -1;

        if ("Both".equalsIgnoreCase(activeTier) || "Dual".equalsIgnoreCase(activeTier)) {
            if (pMini < 0 && pPro < 0) return new DualPrediction(-1, -1, -1, "Both");
            if (pMini < 0) return new DualPrediction(-1, pPro, pPro, "Pro");
            if (pPro < 0) return new DualPrediction(pMini, -1, pMini, "Mini");

            double ensemble = Math.max(pMini, pPro);
            String tag = String.format("Dual [Mini:%.0f%%|Pro:%.0f%%]", pMini * 100, pPro * 100);
            return new DualPrediction(pMini, pPro, ensemble, tag);
        } else if ("Pro".equalsIgnoreCase(activeTier)) {
            return new DualPrediction(-1, pPro, pPro, "Pro");
        } else {
            return new DualPrediction(pMini, -1, pMini, "Mini");
        }
    }

    public double predict(double[] features, double[][] seq, CheckType type) {
        return predictDetailed(features, seq, type).ensembleProb();
    }

    public void trainAsync(String targetTierName, CheckType filterType, java.util.function.Consumer<String> messageCallback) {
        boolean isPro = "Pro".equalsIgnoreCase(targetTierName) || "MaS".equalsIgnoreCase(targetTierName);
        if (isPro && !ru.mevir.nyashac.security.LicenseGuard.isProAllowed()) {
            messageCallback.accept("§cВаша подписка не позволяет использовать или обучать модель Pro!");
            return;
        }

        String tierName = isPro ? "Pro" : "Mini";
        String taskPrefix = isPro ? "pro_" : "mini_";

        if (filterType != null) {
            String taskKey = taskPrefix + filterType.name().toLowerCase();
            if (!activeTrainings.add(taskKey)) {
                messageCallback.accept(String.format("§cОбучение модели %s [%s] уже выполняется в фоне!",
                        tierName, filterType.getDisplayName()));
                return;
            }

            plugin.getServer().getScheduler().runTaskAsynchronously(plugin, () -> {
                try {
                    trainSingleCategory(isPro, filterType, messageCallback);
                } catch (Exception e) {
                    messageCallback.accept("§cОшибка при обучении: " + e.getMessage());
                    plugin.getLogger().severe("Training failed: " + e.getMessage());
                } finally {
                    activeTrainings.remove(taskKey);
                }
            });
        } else {
            messageCallback.accept(String.format(
                    "§aЗапуск параллельного асинхронного обучения всех категорий для модели §b%s§a...",
                    tierName));

            for (CheckType ct : CheckType.values()) {
                String taskKey = taskPrefix + ct.name().toLowerCase();
                if (!activeTrainings.add(taskKey)) {
                    messageCallback.accept(String.format("§eКатегория %s уже обучается, пропуск.", ct.getDisplayName()));
                    continue;
                }

                plugin.getServer().getScheduler().runTaskAsynchronously(plugin, () -> {
                    try {
                        trainSingleCategory(isPro, ct, messageCallback);
                    } catch (Exception e) {
                        messageCallback.accept("§cОшибка при обучении " + ct.getDisplayName() + ": " + e.getMessage());
                    } finally {
                        activeTrainings.remove(taskKey);
                    }
                });
            }
        }
    }

    private ModelShape plannedShape(int samples) {
        if (!plugin.getConfig().getBoolean("training.auto-parameters", true)) {
            return ModelShape.MINI;
        }
        double perSample = plugin.getConfig().getDouble("training.params-per-sample",
                ArchitecturePlanner.DEFAULT_PARAMS_PER_SAMPLE);
        long min = plugin.getConfig().getLong("training.min-parameters",
                ArchitecturePlanner.DEFAULT_MIN_PARAMS);
        long max = plugin.getConfig().getLong("training.max-parameters",
                ArchitecturePlanner.DEFAULT_MAX_PARAMS);
        long target = ArchitecturePlanner.targetParameters(samples, perSample, min, max);
        return ArchitecturePlanner.plan(target);
    }

    private boolean trainSingleCategory(boolean isPro, CheckType type, java.util.function.Consumer<String> messageCallback) {
        String tierName = isPro ? "Pro" : "Mini";
        String catName = type.getDisplayName();

        DataManager.SequenceData seqData;
        try {
            seqData = dataManager.loadSequences(type, isPro);
        } catch (IOException e) {
            seqData = null;
        }

        double[][][] seqs;
        double[][] features;
        int[] labels;
        String[] groups;

        boolean hasSequences = seqData != null && seqData.sequences().length >= 8;
        if (hasSequences) {
            seqs = seqData.sequences();
            features = seqData.features();
            labels = seqData.labels();
            groups = seqData.groups();
        } else {
            DataManager.TrainingData data;
            try {
                data = dataManager.loadData(type, isPro);
            } catch (IOException e) {
                messageCallback.accept("§cОшибка загрузки датасета для " + catName + ": " + e.getMessage());
                return false;
            }
            if (data.features().length < 8) {
                messageCallback.accept(String.format(
                        "§eКатегория §9%s §eпропущена: слишком мало данных (нужно >= 8 сэмплов, сейчас %d)",
                        catName, data.features().length));
                return false;
            }
            features = data.features();
            labels = data.labels();
            groups = null;
            seqs = new double[features.length][][];
            for (int i = 0; i < seqs.length; i++) seqs[i] = new double[HybridNeuralModel.SEQ_LEN][HybridNeuralModel.CHANNELS];
            messageCallback.accept(String.format(
                    "§eВ категории §9%s §eнет записанных последовательностей: модель обучится по агрегатам, временная ветка получит нули. "
                            + "Для полной точности запишите окна через §f/dac start§e.", catName));
        }

        int legit = 0, cheat = 0;
        for (int l : labels) {
            if (l == 0) legit++; else cheat++;
        }
        if (legit < 4 || cheat < 4) {
            messageCallback.accept(String.format(
                    "§cКатегория §9%s §cпропущена: нужны оба класса (сейчас Legit: %d, Cheat: %d)",
                    catName, legit, cheat));
            return false;
        }

        ModelShape shape = plannedShape(seqs.length);
        BaseNeuralModel previous = isPro ? proCategoryModels.get(type) : miniCategoryModels.get(type);

        MiniModel modelToTrain = new MiniModel(shape);
        if (previous instanceof HybridNeuralModel oldModel) {
            modelToTrain.inheritMemory(oldModel);
            int mem = modelToTrain.getMemorySize();
            if (mem > 0) {
                messageCallback.accept(String.format(
                        "§7Наследую память прошлых обучений: §f%d §7окон, словарь §f%d §7символов.",
                        mem, modelToTrain.getTokenizerSize() / 2));
            }
        }

        int paramCount = modelToTrain.getParameterCount();
        String mode = hasSequences ? "тики + геометрия + агрегаты (гибрид)" : "только агрегаты";

        if (plugin.getConfig().getBoolean("training.auto-parameters", true)) {
            messageCallback.accept(String.format(
                    "§7Размер %s подобран под §f%d §7окон: §f%s §7→ §e%,d §7параметров (≈§f%.2f§7 на окно, ≥§f%,d§7, ≤§f%,d§7).",
                    tierName, seqs.length, shape, paramCount,
                    paramCount / (double) Math.max(1, seqs.length),
                    plugin.getConfig().getLong("training.min-parameters", ArchitecturePlanner.DEFAULT_MIN_PARAMS),
                    plugin.getConfig().getLong("training.max-parameters", ArchitecturePlanner.DEFAULT_MAX_PARAMS)));
        }

        messageCallback.accept(String.format(
                "§aЗапуск обучения §b%s §7[%s]§a. Окон: §f%d §a(Legit: §2%d§a, Cheat: §c%d§a) | Параметров: §e%,d §a| Вход: §f%s",
                tierName, catName, features.length, legit, cheat, paramCount, mode));

        int epochs = plugin.getConfig().getInt("training.epochs",
                plugin.getConfig().getInt("training.mini.epochs", 300));
        double lr = plugin.getConfig().getDouble("training.learning-rate",
                plugin.getConfig().getDouble("training.mini.learning-rate", 0.004));
        double weightDecay = plugin.getConfig().getDouble("training.weight-decay",
                plugin.getConfig().getDouble("training.mini.weight-decay", 0.003));

        messageCallback.accept(String.format(
                "§7График обучения (общий для Mini и Pro): эпох §f%d§7, lr §f%.4f§7, weight decay §f%.4f§7.",
                epochs, lr, weightDecay));

        String taskKey = (isPro ? "pro_" : "mini_") + type.name().toLowerCase();
        stopRequested.remove(taskKey);

        final double[] lossTracker = new double[]{-1.0, 0.9};

        BaseNeuralModel.TrainResult result = modelToTrain.trainSequences(seqs, features, labels, groups,
                epochs, lr, weightDecay,
                (epoch, total, loss, acc) -> reportEpoch(messageCallback, tierName, catName, lossTracker, epoch, total, loss, acc),
                () -> stopRequested.contains(taskKey));

        boolean wasManuallyStopped = stopRequested.remove(taskKey);

        for (String line : result.log()) {
            if (line.contains("остановлен") || line.contains("остановка") || line.contains("Готово")
                    || line.contains("прервано") || line.contains("Лучшая эпоха")
                    || line.contains("Разбиение") || line.contains("Итог")
                    || line.contains("Early stopping")) {
                messageCallback.accept(line);
            }
        }

        if (result.finalAccuracy() == 0 && result.finalLoss() == 0) {
            return false;
        }

        String suffix = "_" + type.name().toLowerCase();
        String tierPrefix = isPro ? "model_pro" : "model_mini";
        File modelFile = new File(plugin.getDataFolder(), tierPrefix + suffix + ".dat");
        try {
            modelToTrain.save(modelFile);

            if (type == CheckType.AIM) {
                File defaultFile = new File(plugin.getDataFolder(), tierPrefix + ".dat");
                modelToTrain.save(defaultFile);
            }

            if (isPro) proCategoryModels.put(type, modelToTrain);
            else miniCategoryModels.put(type, modelToTrain);

            if (wasManuallyStopped) {
                messageCallback.accept(String.format(
                        "§e§lМодель %s [%s] остановлена и сохранена! §f(Loss: §e%.4f§f, Acc: §a%.1f%%, Весов: §e%,d§f)",
                        tierName, catName, result.finalLoss(), result.finalAccuracy(), paramCount));
            } else {
                messageCallback.accept(String.format(
                        "§a§lМодель %s [%s] успешно обучена и обновлена! §f(Loss: §e%.4f§f, Acc: §a%.1f%%, Весов: §e%,d§f)",
                        tierName, catName, result.finalLoss(), result.finalAccuracy(), paramCount));
            }
            return true;
        } catch (IOException e) {
            messageCallback.accept("§cОшибка сохранения модели " + modelFile.getName() + ": " + e.getMessage());
            return false;
        }
    }

    private static void reportEpoch(java.util.function.Consumer<String> messageCallback, String tierName,
                                    String catName, double[] lossTracker, int epoch, int total, double loss, double acc) {
        String diffStr = "";
        if (lossTracker[0] >= 0) {
            double d = loss - lossTracker[0];
            diffStr = String.format(" §7(Δ §%c%+.4f§7)", d <= 0 ? 'a' : 'c', d);
        }
        lossTracker[0] = loss;

        String mileStr = "";
        if (loss <= lossTracker[1] && lossTracker[1] >= 0.05) {
            mileStr = String.format(" §b★ [Loss ≤ %.1f]§7", lossTracker[1]);
            while (lossTracker[1] >= loss && lossTracker[1] >= 0.05) {
                lossTracker[1] -= 0.1;
            }
        }

        messageCallback.accept(String.format(
                "§7[%s:%s] Эпоха §e%d§7/§e%d §7— Loss: §f%.4f%s | Точность: §a%.1f%%%s",
                tierName, catName, epoch, total, loss, diffStr, acc, mileStr));
    }
}
