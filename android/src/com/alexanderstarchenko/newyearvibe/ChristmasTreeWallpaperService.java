package com.alexanderstarchenko.newyearvibe;

public final class ChristmasTreeWallpaperService extends NewYearWallpaperService {
    @Override
    protected int getServiceDefaultScene() {
        return AppConfig.SCENE_TREE;
    }

    @Override
    protected String getServiceTag() {
        return "tree";
    }
}
