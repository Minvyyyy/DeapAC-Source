package ru.mevir.nyashac.ml;

import java.io.File;
import java.io.IOException;

public class MiniModel extends HybridNeuralModel {

    private static final int MAGIC = 0x4D494E48;

    public MiniModel() {
        this(ModelShape.MINI);
    }

    public MiniModel(ModelShape shape) {
        super("Mini", MAGIC, shape);
    }

    @Override
    protected boolean isAcceptedKind(int fileKind) {
        return fileKind == MAGIC || fileKind == 0x4D615348 || fileKind == 0x50524F48;
    }

    public static MiniModel load(File file) throws IOException {
        MiniModel m = new MiniModel(peekShape(file, MAGIC));
        m.readFrom(file);
        return m;
    }
}
