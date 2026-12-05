package com.alexanderstarchenko.newyearvibe;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.WallpaperManager;
import android.content.ComponentName;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.PorterDuff;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Spinner;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public final class MainActivity extends Activity {
    private AppConfig cfg;
    private boolean syncingUi = false;
    private boolean syncingSpinners = false;
    private int spinnerSyncToken = 0;
    private boolean activityVisible = false;
    private final SoundEngineAndroid previewSound = new SoundEngineAndroid();

    // UI Controls
    private SeekBar sbIntensity, sbWind, sbFlakeSize, sbPile, sbDepth3d, sbFrost, sbVolume;
    private TextView lblIntensity, lblWind, lblFlakeSize, lblPile, lblDepth3d, lblFrost, lblVolume;
    private Switch swShowTreeBody, sw3dTilt, swTouch, swFrostCorners, swGarlands, swMountains,
            swSanta, swWindGusts, swSparkles, swBatterySaver, swFireplace, swShakeBells;
    private Spinner spTheme, spFps;

    private Button btnSceneForest, btnSceneTree;
    private TextView txtUpdateStatus;
    private ProgressBar progressUpdate;
    private Button btnCheckUpdates;
    private Button btnInstallUpdate;
    private boolean checkingUpdates = false;

    private UpdateLogic.ManifestInfo cachedManifest;
    private UpdateLogic.ReleaseEntry availableNewerRelease;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        cfg = ConfigStore.load(this);

        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(Color.rgb(11, 18, 34));
        scroll.setFillViewport(true);
        scroll.setClipToPadding(false);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(16);
        root.setPadding(pad, pad, pad, dp(40));
        scroll.addView(root, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // Edge-to-edge safe padding for modern Android status/navigation bars
        scroll.setOnApplyWindowInsetsListener((v, insets) -> {
            int[] bars = extractSystemBarInsets(insets);
            root.setPadding(pad, pad + bars[0], pad, dp(40) + bars[1]);
            return insets;
        });

        buildHeaderCard(root);
        buildSnowAnd3dCard(root);
        buildVisualsCard(root);
        buildBatteryCard(root);
        buildAudioCard(root);
        buildUpdateAndRollbackCard(root);

        setContentView(scroll);
        scroll.requestApplyInsets();
        syncUiFromConfig();
    }

    @Override
    protected void onResume() {
        super.onResume();
        activityVisible = true;
        UpdateManager.resumePendingInstallIfAllowed(this);
        previewSound.update(this, cfg.enableFireplaceSound, true, cfg.soundVolume);
        if (cfg.enableShakeBells && cfg.soundVolume > 0) {
            previewSound.preloadShakeBells(this);
        }
    }

    @Override
    protected void onPause() {
        activityVisible = false;
        previewSound.shutdown();
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        activityVisible = false;
        previewSound.shutdown();
        super.onDestroy();
    }

    private void buildHeaderCard(LinearLayout root) {
        LinearLayout card = makeCard();
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);

        ImageView icon = new ImageView(this);
        icon.setImageResource(R.mipmap.ic_launcher);
        LinearLayout.LayoutParams iconLp = new LinearLayout.LayoutParams(dp(54), dp(54));
        iconLp.rightMargin = dp(14);
        row.addView(icon, iconLp);

        LinearLayout titleCol = new LinearLayout(this);
        titleCol.setOrientation(LinearLayout.VERTICAL);
        TextView title = makeTitle("New Year Vibe 3D", 20);
        TextView subtitle = makeSubtitle("Версия v" + UpdateManager.getInstalledVersionName(this)
                + " • 3D живые обои для Android", 13);
        titleCol.addView(title);
        titleCol.addView(subtitle);
        row.addView(titleCol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.0f));
        card.addView(row);

        TextView sceneLbl = makeSubtitle("Выбор сцены обоев:", 13);
        LinearLayout.LayoutParams lpSceneLbl = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lpSceneLbl.topMargin = dp(12);
        lpSceneLbl.bottomMargin = dp(6);
        card.addView(sceneLbl, lpSceneLbl);

        LinearLayout sceneRow = new LinearLayout(this);
        sceneRow.setOrientation(LinearLayout.HORIZONTAL);

        btnSceneForest = makeSecondaryButton("Зимний лес");
        btnSceneForest.setTextSize(13);
        btnSceneForest.setOnClickListener(v -> {
            cfg.scene = AppConfig.SCENE_FOREST;
            cfg.clamp();
            ConfigStore.save(this, cfg);
            ConfigStore.setLastAppliedService(this, "forest");
            updateSceneButtons();
        });
        LinearLayout.LayoutParams lpSf = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.0f);
        lpSf.rightMargin = dp(6);
        sceneRow.addView(btnSceneForest, lpSf);

        btnSceneTree = makeSecondaryButton("Новогодняя ёлка");
        btnSceneTree.setTextSize(13);
        btnSceneTree.setOnClickListener(v -> {
            cfg.scene = AppConfig.SCENE_TREE;
            cfg.clamp();
            ConfigStore.save(this, cfg);
            ConfigStore.setLastAppliedService(this, "tree");
            updateSceneButtons();
        });
        LinearLayout.LayoutParams lpSt = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.0f);
        lpSt.leftMargin = dp(6);
        sceneRow.addView(btnSceneTree, lpSt);
        card.addView(sceneRow);

        swShowTreeBody = addSwitchRow(card, "Показывать саму 3D-ёлку (хвою, мишуру и шары)");
        LinearLayout.LayoutParams lpTreeBody = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lpTreeBody.topMargin = dp(6);
        swShowTreeBody.setLayoutParams(lpTreeBody);

        Button btnApply = makePrimaryButton("Установить живые обои", Color.rgb(34, 134, 224));
        btnApply.setOnClickListener(v -> openLiveWallpaperChooser());
        LinearLayout.LayoutParams lpApply = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lpApply.topMargin = dp(10);
        card.addView(btnApply, lpApply);

        LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams lpAct = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lpAct.topMargin = dp(8);

        Button btnResetSnow = makeSecondaryButton("Сбросить снег");
        btnResetSnow.setOnClickListener(v -> {
            ConfigStore.triggerResetSnow(this);
            toast("Снег сброшен — снегопад начался заново");
        });
        LinearLayout.LayoutParams lpHalf1 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.0f);
        lpHalf1.rightMargin = dp(6);
        actions.addView(btnResetSnow, lpHalf1);

        Button btnRestoreWallpaper = makeSecondaryButton("Вернуть обычные обои");
        btnRestoreWallpaper.setOnClickListener(v -> confirmRestoreStaticWallpaper());
        LinearLayout.LayoutParams lpHalf2 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.0f);
        lpHalf2.leftMargin = dp(6);
        actions.addView(btnRestoreWallpaper, lpHalf2);

        card.addView(actions, lpAct);
        root.addView(card, cardLayoutParams());
    }

    private void updateSceneButtons() {
        boolean isTree = (cfg != null && cfg.scene == AppConfig.SCENE_TREE);
        if (btnSceneForest != null) {
            btnSceneForest.setBackground(makeRoundedRect(
                    isTree ? Color.rgb(32, 48, 78) : Color.rgb(36, 126, 206), dp(10)));
            btnSceneForest.setTextColor(isTree ? Color.rgb(196, 212, 236) : Color.WHITE);
        }
        if (btnSceneTree != null) {
            btnSceneTree.setBackground(makeRoundedRect(
                    isTree ? Color.rgb(36, 146, 88) : Color.rgb(32, 48, 78), dp(10)));
            btnSceneTree.setTextColor(isTree ? Color.WHITE : Color.rgb(196, 212, 236));
        }
    }

    private void buildSnowAnd3dCard(LinearLayout root) {
        LinearLayout card = makeCard();
        card.addView(makeSectionHeader("Снегопад и 3D-объём"));

        // Presets row
        LinearLayout presets = new LinearLayout(this);
        presets.setOrientation(LinearLayout.HORIZONTAL);
        String[] presetNames = {"Лёгкий", "Уютный", "Снегопад", "Метель"};
        for (int i = 0; i < presetNames.length; i++) {
            final int idx = i;
            Button b = makeSecondaryButton(presetNames[i]);
            b.setTextSize(12);
            b.setPadding(dp(4), dp(8), dp(4), dp(8));
            b.setOnClickListener(v -> {
                cfg.applyPreset(idx);
                ConfigStore.save(this, cfg);
                syncUiFromConfig();
                toast("Режим: " + presetNames[idx]);
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.0f);
            if (i < presetNames.length - 1) lp.rightMargin = dp(6);
            presets.addView(b, lp);
        }
        LinearLayout.LayoutParams lpPre = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lpPre.bottomMargin = dp(10);
        card.addView(presets, lpPre);

        SeekRow rInt = addSeekRow(card, "Интенсивность", 5, 100);
        sbIntensity = rInt.seek; lblIntensity = rInt.value;

        SeekRow rWind = addSeekRow(card, "Ветер", 0, 200);
        sbWind = rWind.seek; lblWind = rWind.value;

        SeekRow rSize = addSeekRow(card, "Размер снежинок", 50, 200);
        sbFlakeSize = rSize.seek; lblFlakeSize = rSize.value;

        SeekRow rPile = addSeekRow(card, "Прослойка снега снизу", 0, 5);
        sbPile = rPile.seek; lblPile = rPile.value;

        SeekRow rDepth = addSeekRow(card, "Глубина 3D-параллакса", 0, 150);
        sbDepth3d = rDepth.seek; lblDepth3d = rDepth.value;

        sw3dTilt = addSwitchRow(card, "3D-наклон телефона (гироскоп / гравитация)");
        swTouch = addSwitchRow(card, "Раздувать и сдвигать снег касаниями");

        root.addView(card, cardLayoutParams());
    }

    private void buildVisualsCard(LinearLayout root) {
        LinearLayout card = makeCard();
        card.addView(makeSectionHeader("Оформление, мороз и фишки"));

        spTheme = addSpinnerRow(card, "Новогодняя тема",
                new String[]{"Классическая зима", "Северное сияние", "Золотой праздник"});

        SeekRow rFrost = addSeekRow(card, "Сила морозных узоров", 0, 100);
        sbFrost = rFrost.seek; lblFrost = rFrost.value;

        swFrostCorners = addSwitchRow(card, "Морозные узоры по углам экрана");
        swGarlands = addSwitchRow(card, "Праздничная гирлянда сверху");
        swMountains = addSwitchRow(card, "3D-горы и заснеженный лес");
        swSanta = addSwitchRow(card, "Пролёт Санты с оленями");
        swWindGusts = addSwitchRow(card, "Порывы ветра");
        swSparkles = addSwitchRow(card, "Искрящиеся снежинки и снег снизу");

        root.addView(card, cardLayoutParams());
    }

    private void buildBatteryCard(LinearLayout root) {
        LinearLayout card = makeCard();
        card.addView(makeSectionHeader("Батарея и производительность"));

        spFps = addSpinnerRow(card, "Частота кадров",
                new String[]{"30 FPS — максимально экономно", "45 FPS — баланс (рекомендуется)", "60 FPS — максимально плавно"});

        swBatterySaver = addSwitchRow(card, "Авто-экономия при Battery Saver (снижать FPS и датчики)");

        TextView note = makeSubtitle(
                "Когда экран выключен или открыто другое приложение, рендер, датчики и звук полностью останавливаются (0% нагрузки на CPU).",
                12);
        LinearLayout.LayoutParams lpNote = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lpNote.topMargin = dp(6);
        card.addView(note, lpNote);

        root.addView(card, cardLayoutParams());
    }

    private void buildAudioCard(LinearLayout root) {
        LinearLayout card = makeCard();
        card.addView(makeSectionHeader("Уютный звук (на рабочем столе и при настройке)"));

        swFireplace = addSwitchRow(card, "Тихий треск камина");
        swShakeBells = addSwitchRow(card, "Колокольчики при встряхивании телефона");

        SeekRow rVol = addSeekRow(card, "Громкость", 0, 100);
        sbVolume = rVol.seek; lblVolume = rVol.value;

        root.addView(card, cardLayoutParams());
    }

    private void buildUpdateAndRollbackCard(LinearLayout root) {
        LinearLayout card = makeCard();
        card.addView(makeSectionHeader("Обновления и резервные копии"));

        txtUpdateStatus = makeSubtitle("Нажмите «Проверить обновления», чтобы проверить выход новой версии на GitHub.", 13);
        LinearLayout.LayoutParams lpSt = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lpSt.bottomMargin = dp(8);
        card.addView(txtUpdateStatus, lpSt);

        progressUpdate = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        progressUpdate.setMax(100);
        progressUpdate.setVisibility(View.GONE);
        LinearLayout.LayoutParams lpProg = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lpProg.bottomMargin = dp(8);
        card.addView(progressUpdate, lpProg);

        btnCheckUpdates = makePrimaryButton("Проверить обновления", Color.rgb(42, 114, 194));
        btnCheckUpdates.setOnClickListener(v -> checkUpdatesNow());
        card.addView(btnCheckUpdates, buttonMargins());

        btnInstallUpdate = makePrimaryButton("Скачать и установить поверх старой", Color.rgb(40, 156, 94));
        btnInstallUpdate.setVisibility(View.GONE);
        btnInstallUpdate.setOnClickListener(v -> startUpdateInstall());
        card.addView(btnInstallUpdate, buttonMargins());

        LinearLayout dlRow = new LinearLayout(this);
        dlRow.setOrientation(LinearLayout.HORIZONTAL);

        Button btnExport = makeSecondaryButton("Бэкап текущего APK + настроек");
        btnExport.setTextSize(12);
        btnExport.setOnClickListener(v -> {
            btnExport.setEnabled(false);
            toast("Создаю резервную копию APK и настроек...");
            final android.content.Context appCtx = getApplicationContext();
            new Thread(() -> {
                boolean ok = UpdateManager.backupCurrentApkToStorage(appCtx);
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    btnExport.setEnabled(true);
                    toast(ok
                            ? "Копия APK и настроек сохранена в Загрузки/NewYearVibe"
                            : "Не удалось сохранить резервную копию APK");
                });
            }, "NYVBackupThread").start();
        });
        LinearLayout.LayoutParams lpD1 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.0f);
        lpD1.rightMargin = dp(6);
        dlRow.addView(btnExport, lpD1);

        Button btnImport = makeSecondaryButton("Восстановить из Загрузок");
        btnImport.setTextSize(12);
        btnImport.setOnClickListener(v -> {
            AppConfig loaded = ConfigStore.importSettingsFromDownloads(this);
            if (loaded != null) {
                cfg = loaded;
                syncUiFromConfig();
                toast("Настройки восстановлены из Загрузок");
            } else {
                toast("Файл настроек в Загрузках не найден");
            }
        });
        LinearLayout.LayoutParams lpD2 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.0f);
        lpD2.leftMargin = dp(6);
        dlRow.addView(btnImport, lpD2);
        card.addView(dlRow, buttonMargins());

        Button btnRollbackVersion = makeSecondaryButton("Откатить на предыдущую версию программы");
        btnRollbackVersion.setOnClickListener(v -> openRollbackPicker());
        card.addView(btnRollbackVersion, buttonMargins());

        Button btnResetDefaults = makeSecondaryButton("Сбросить настройки по умолчанию");
        btnResetDefaults.setOnClickListener(v -> {
            cfg = ConfigStore.resetToDefaults(this);
            syncUiFromConfig();
            toast("Настройки сброшены по умолчанию");
        });
        card.addView(btnResetDefaults, buttonMargins());

        root.addView(card, cardLayoutParams());
    }

    private void openLiveWallpaperChooser() {
        try {
            Class<?> serviceCls = (cfg != null && cfg.scene == AppConfig.SCENE_TREE)
                    ? ChristmasTreeWallpaperService.class
                    : NewYearWallpaperService.class;
            Intent intent = new Intent(WallpaperManager.ACTION_CHANGE_LIVE_WALLPAPER);
            intent.putExtra(WallpaperManager.EXTRA_LIVE_WALLPAPER_COMPONENT,
                    new ComponentName(this, serviceCls));
            startActivity(intent);
        } catch (Throwable t) {
            try {
                startActivity(new Intent(WallpaperManager.ACTION_LIVE_WALLPAPER_CHOOSER));
            } catch (Throwable t2) {
                toast("Откройте выбор живых обоев в настройках экрана устройства");
            }
        }
    }

    private void confirmRestoreStaticWallpaper() {
        new AlertDialog.Builder(this)
                .setTitle("Вернуть обычные обои")
                .setMessage("Сбросить живые обои New Year Vibe и вернуть стандартные обои системы (или выбрать новые обои)?")
                .setPositiveButton("Сбросить на стандартные", (d, w) -> {
                    try {
                        WallpaperManager.getInstance(this).clear();
                        toast("Живые обои отключены");
                    } catch (Throwable t) {
                        openWallpaperChooserFallback();
                    }
                })
                .setNeutralButton("Выбрать картинку...", (d, w) -> openWallpaperChooserFallback())
                .setNegativeButton("Отмена", null)
                .show();
    }

    private void openWallpaperChooserFallback() {
        try {
            startActivity(Intent.createChooser(
                    new Intent(Intent.ACTION_SET_WALLPAPER), "Выберите обои"));
        } catch (Throwable t) {
            toast("Откройте Настройки -> Обои, чтобы выбрать стандартные обои");
        }
    }

    private void checkUpdatesNow() {
        if (checkingUpdates) return;
        checkingUpdates = true;
        if (btnCheckUpdates != null) btnCheckUpdates.setEnabled(false);
        txtUpdateStatus.setText("Проверяю обновления...");
        btnInstallUpdate.setVisibility(View.GONE);
        UpdateManager.checkForUpdates(this, new UpdateManager.ManifestCallback() {
            @Override
            public void onSuccess(UpdateLogic.ManifestInfo manifest, int localCode, String localName) {
                if (isFinishing() || isDestroyed()) return;
                checkingUpdates = false;
                if (btnCheckUpdates != null) btnCheckUpdates.setEnabled(true);
                cachedManifest = manifest;
                if (manifest.latest != null && UpdateLogic.isNewer(manifest.latest.versionCode, localCode)) {
                    availableNewerRelease = manifest.latest;
                    txtUpdateStatus.setText(String.format(Locale.US,
                            "Доступна новая версия v%s (у вас v%s)!\n%s",
                            manifest.latest.versionName, localName, manifest.latest.changelog));
                    btnInstallUpdate.setVisibility(View.VISIBLE);
                } else {
                    availableNewerRelease = null;
                    txtUpdateStatus.setText(String.format(Locale.US,
                            "У вас установлена актуальная версия v%s.", localName));
                    btnInstallUpdate.setVisibility(View.GONE);
                }
            }

            @Override
            public void onError(String message) {
                if (isFinishing() || isDestroyed()) return;
                checkingUpdates = false;
                if (btnCheckUpdates != null) btnCheckUpdates.setEnabled(true);
                txtUpdateStatus.setText(message);
            }
        });
    }

    private void startUpdateInstall() {
        if (availableNewerRelease == null) return;
        progressUpdate.setVisibility(View.VISIBLE);
        progressUpdate.setProgress(0);
        btnInstallUpdate.setEnabled(false);

        UpdateManager.downloadAndInstallUpdate(this, availableNewerRelease, new UpdateManager.ProgressCallback() {
            @Override
            public void onProgress(int percent, String status) {
                if (isFinishing() || isDestroyed()) return;
                progressUpdate.setProgress(percent);
                txtUpdateStatus.setText(status);
            }

            @Override
            public void onComplete(String message) {
                if (isFinishing() || isDestroyed()) return;
                btnInstallUpdate.setEnabled(true);
                progressUpdate.setVisibility(View.GONE);
                txtUpdateStatus.setText(message);
            }

            @Override
            public void onError(String message) {
                if (isFinishing() || isDestroyed()) return;
                btnInstallUpdate.setEnabled(true);
                progressUpdate.setVisibility(View.GONE);
                txtUpdateStatus.setText(message);
            }
        });
    }

    private void openRollbackPicker() {
        List<UpdateManager.LocalBackup> locals = UpdateManager.listLocalBackups(this);
        int localCode = UpdateManager.getInstalledVersionCode(this);

        List<String> labels = new ArrayList<>();
        List<Runnable> actions = new ArrayList<>();

        for (UpdateManager.LocalBackup b : locals) {
            labels.add("Локальная копия: " + b.name + " (" + (b.sizeBytes / 1024) + " КБ)");
            actions.add(() -> UpdateManager.prepareRollbackFromLocalBackup(this, b, simpleProgressCb()));
        }

        if (cachedManifest != null) {
            for (UpdateLogic.ReleaseEntry r : cachedManifest.versions) {
                if (UpdateLogic.isOlder(r.versionCode, localCode)) {
                    labels.add("Скачать с GitHub: v" + r.versionName + " (" + r.date + ")");
                    actions.add(() -> UpdateManager.prepareRollbackFromRemote(this, r, simpleProgressCb()));
                }
            }
        }

        if (labels.isEmpty()) {
            new AlertDialog.Builder(this)
                    .setTitle("Откат версии")
                    .setMessage("Сохранённых старых версий пока нет. Сначала нажмите «Бэкап APK + настроек» или «Проверить обновления», чтобы загрузить список доступных релизов с GitHub.")
                    .setPositiveButton("Понятно", null)
                    .show();
            return;
        }

        new AlertDialog.Builder(this)
                .setTitle("Выберите версию для отката")
                .setItems(labels.toArray(new String[0]), (d, which) -> actions.get(which).run())
                .setNegativeButton("Отмена", null)
                .show();
    }

    private UpdateManager.ProgressCallback simpleProgressCb() {
        progressUpdate.setVisibility(View.VISIBLE);
        progressUpdate.setProgress(0);
        return new UpdateManager.ProgressCallback() {
            @Override
            public void onProgress(int percent, String status) {
                if (isFinishing() || isDestroyed()) return;
                progressUpdate.setProgress(percent);
                txtUpdateStatus.setText(status);
            }

            @Override
            public void onComplete(String message) {
                if (isFinishing() || isDestroyed()) return;
                progressUpdate.setVisibility(View.GONE);
                txtUpdateStatus.setText(message);
            }

            @Override
            public void onError(String message) {
                if (isFinishing() || isDestroyed()) return;
                progressUpdate.setVisibility(View.GONE);
                txtUpdateStatus.setText(message);
            }
        };
    }

    private void syncUiFromConfig() {
        syncingUi = true;
        syncingSpinners = true;
        final int token = ++spinnerSyncToken;

        sbIntensity.setProgress(Math.round(cfg.intensity * 100.0f));
        sbWind.setProgress(Math.round((cfg.windStrength + 1.0f) * 100.0f));
        sbFlakeSize.setProgress(Math.round(cfg.flakeSize * 100.0f));
        sbPile.setProgress(Math.round(cfg.maxBottomPileFrac * 100.0f));
        sbDepth3d.setProgress(Math.round(cfg.depth3dStrength * 100.0f));
        sbFrost.setProgress(Math.round(cfg.frostIntensity * 100.0f));
        sbVolume.setProgress(cfg.soundVolume);

        swShowTreeBody.setChecked(cfg.showTreeBody);
        sw3dTilt.setChecked(cfg.enable3dTilt);
        swTouch.setChecked(cfg.touchInteraction);
        swFrostCorners.setChecked(cfg.enableFrostCorners);
        swGarlands.setChecked(cfg.enableGarlands);
        swMountains.setChecked(cfg.enableMountains);
        swSanta.setChecked(cfg.enableSantaSleigh);
        swWindGusts.setChecked(cfg.enableWindGusts);
        swSparkles.setChecked(cfg.enableSparkles);
        swBatterySaver.setChecked(cfg.autoBatterySaver);
        swFireplace.setChecked(cfg.enableFireplaceSound);
        swShakeBells.setChecked(cfg.enableShakeBells);

        int themeIdx = Math.max(0, Math.min(2, cfg.theme));
        spTheme.setSelection(themeIdx, false);
        int fpsIdx = (cfg.targetFps <= 35) ? 0 : (cfg.targetFps <= 52 ? 1 : 2);
        spFps.setSelection(fpsIdx, false);

        updateValueLabels();
        updateSceneButtons();
        syncingUi = false;
        previewSound.update(this, cfg.enableFireplaceSound, activityVisible, cfg.soundVolume);
        if (activityVisible && cfg.enableShakeBells && cfg.soundVolume > 0) {
            previewSound.preloadShakeBells(this);
        }
        spFps.post(() -> {
            if (spinnerSyncToken == token) {
                syncingSpinners = false;
            }
        });
    }

    private void applyUiToConfig() {
        if (syncingUi) return;
        boolean bellsTurnedOn = !cfg.enableShakeBells && swShakeBells.isChecked();

        cfg.intensity = sbIntensity.getProgress() / 100.0f;
        cfg.windStrength = (sbWind.getProgress() - 100) / 100.0f;
        cfg.flakeSize = sbFlakeSize.getProgress() / 100.0f;
        cfg.maxBottomPileFrac = sbPile.getProgress() / 100.0f;
        cfg.depth3dStrength = sbDepth3d.getProgress() / 100.0f;
        cfg.frostIntensity = sbFrost.getProgress() / 100.0f;
        cfg.soundVolume = sbVolume.getProgress();

        cfg.showTreeBody = swShowTreeBody.isChecked();
        cfg.enable3dTilt = sw3dTilt.isChecked();
        cfg.touchInteraction = swTouch.isChecked();
        cfg.enableFrostCorners = swFrostCorners.isChecked();
        cfg.enableGarlands = swGarlands.isChecked();
        cfg.enableMountains = swMountains.isChecked();
        cfg.enableSantaSleigh = swSanta.isChecked();
        cfg.enableWindGusts = swWindGusts.isChecked();
        cfg.enableSparkles = swSparkles.isChecked();
        cfg.autoBatterySaver = swBatterySaver.isChecked();
        cfg.enableFireplaceSound = swFireplace.isChecked();
        cfg.enableShakeBells = swShakeBells.isChecked();

        if (!syncingSpinners) {
            cfg.theme = spTheme.getSelectedItemPosition();
            int fpsSel = spFps.getSelectedItemPosition();
            cfg.targetFps = (fpsSel == 0) ? 30 : (fpsSel == 2 ? 60 : 45);
        }

        cfg.clamp();
        updateValueLabels();
        ConfigStore.save(this, cfg);
        previewSound.update(this, cfg.enableFireplaceSound, activityVisible, cfg.soundVolume);
        if (bellsTurnedOn && activityVisible && cfg.soundVolume > 0) {
            previewSound.playShakeBells(this, cfg.soundVolume, 0.85f);
        }
    }

    private void updateValueLabels() {
        lblIntensity.setText(Math.round(cfg.intensity * 100.0f) + "%");
        int wPct = Math.round(cfg.windStrength * 100.0f);
        lblWind.setText((wPct > 0 ? "+" : "") + wPct + "%");
        lblFlakeSize.setText(Math.round(cfg.flakeSize * 100.0f) + "%");
        lblPile.setText(Math.round(cfg.maxBottomPileFrac * 100.0f) + "%");
        lblDepth3d.setText(Math.round(cfg.depth3dStrength * 100.0f) + "%");
        lblFrost.setText(Math.round(cfg.frostIntensity * 100.0f) + "%");
        lblVolume.setText(cfg.soundVolume + "%");
    }

    // ---- UI Helpers ----

    private static final class SeekRow {
        SeekBar seek;
        TextView value;
    }

    private SeekRow addSeekRow(LinearLayout parent, String title, final int minVal, int maxVal) {
        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        TextView lbl = makeSubtitle(title, 14);
        lbl.setTextColor(Color.rgb(230, 238, 252));
        TextView val = makeSubtitle("", 14);
        val.setTextColor(Color.rgb(125, 205, 255));
        val.setGravity(Gravity.END);

        top.addView(lbl, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.0f));
        top.addView(val, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        parent.addView(top);

        SeekBar sb = new SeekBar(this);
        sb.setMax(maxVal);
        if (Build.VERSION.SDK_INT >= 26) {
            sb.setMin(minVal);
        }
        sb.setThumbTintList(ColorStateList.valueOf(0xFF38BDF8));
        sb.setThumbTintMode(PorterDuff.Mode.SRC_IN);
        sb.setProgressTintList(ColorStateList.valueOf(0xFF38BDF8));
        sb.setProgressTintMode(PorterDuff.Mode.SRC_IN);
        sb.setProgressBackgroundTintList(ColorStateList.valueOf(0xFF334155));
        sb.setProgressBackgroundTintMode(PorterDuff.Mode.SRC_IN);

        sb.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                if (fromUser) {
                    if (Build.VERSION.SDK_INT < 26 && progress < minVal) {
                        seekBar.setProgress(minVal);
                        return;
                    }
                    applyUiToConfig();
                }
            }

            @Override
            public void onStartTrackingTouch(SeekBar seekBar) {}

            @Override
            public void onStopTrackingTouch(SeekBar seekBar) {
                if (!syncingUi) {
                    applyUiToConfig();
                }
            }
        });
        LinearLayout.LayoutParams lpSb = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lpSb.bottomMargin = dp(8);
        parent.addView(sb, lpSb);

        SeekRow row = new SeekRow();
        row.seek = sb;
        row.value = val;
        return row;
    }

    private Switch addSwitchRow(LinearLayout parent, String label) {
        Switch sw = new Switch(this);
        sw.setText(label);
        sw.setTextColor(0xFFF1F5F9);
        sw.setTextSize(14);
        sw.setSwitchPadding(dp(12));
        sw.setPadding(0, dp(8), 0, dp(8));

        int[][] states = new int[][]{
                new int[]{android.R.attr.state_checked},
                new int[]{}
        };
        ColorStateList thumbTint = new ColorStateList(states, new int[]{0xFFF0F9FF, 0xFFCBD5E1});
        ColorStateList trackTint = new ColorStateList(states, new int[]{0xFF38BDF8, 0xFF475569});
        if (Build.VERSION.SDK_INT >= 23) {
            sw.setThumbTintList(thumbTint);
            sw.setThumbTintMode(PorterDuff.Mode.SRC_IN);
            sw.setTrackTintList(trackTint);
            sw.setTrackTintMode(PorterDuff.Mode.SRC_IN);
        }

        sw.setOnCheckedChangeListener((btn, checked) -> applyUiToConfig());
        parent.addView(sw);
        return sw;
    }

    private Spinner addSpinnerRow(LinearLayout parent, String label, String[] items) {
        TextView lbl = makeSubtitle(label, 14);
        lbl.setTextColor(Color.rgb(230, 238, 252));
        LinearLayout.LayoutParams lpLbl = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lpLbl.topMargin = dp(4);
        parent.addView(lbl, lpLbl);

        Spinner sp = new Spinner(this);
        sp.setBackgroundTintList(ColorStateList.valueOf(0xFF94A3B8));
        GradientDrawable popupBg = new GradientDrawable();
        popupBg.setColor(0xFF0F172A);
        popupBg.setCornerRadius(dp(12));
        popupBg.setStroke(dp(1), 0xFF334155);
        sp.setPopupBackgroundDrawable(popupBg);

        ArrayAdapter<String> adapter = new ArrayAdapter<String>(this,
                android.R.layout.simple_spinner_item, items) {
            @Override
            public View getView(int position, View convertView, ViewGroup parentView) {
                TextView tv = (TextView) super.getView(position, convertView, parentView);
                tv.setTextColor(0xFFF8FAFC);
                tv.setTextSize(14);
                tv.setPadding(dp(8), dp(10), dp(24), dp(10));
                return tv;
            }

            @Override
            public View getDropDownView(int position, View convertView, ViewGroup parentView) {
                TextView tv = (TextView) super.getDropDownView(position, convertView, parentView);
                tv.setTextColor(0xFFF8FAFC);
                tv.setBackgroundColor(Color.TRANSPARENT);
                tv.setTextSize(14);
                tv.setPadding(dp(14), dp(12), dp(14), dp(12));
                return tv;
            }
        };
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        sp.setAdapter(adapter);
        sp.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parentView, View view, int pos, long id) {
                if (syncingUi || syncingSpinners) return;
                if (parentView == spTheme && pos == cfg.theme) return;
                if (parentView == spFps) {
                    int fps = (pos == 0) ? 30 : (pos == 2 ? 60 : 45);
                    if (fps == cfg.targetFps) return;
                }
                applyUiToConfig();
            }

            @Override
            public void onNothingSelected(AdapterView<?> parentView) {}
        });
        LinearLayout.LayoutParams lpSp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lpSp.bottomMargin = dp(10);
        parent.addView(sp, lpSp);
        return sp;
    }

    private LinearLayout makeCard() {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(16), dp(14), dp(16), dp(14));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.rgb(19, 30, 56));
        bg.setCornerRadius(dp(16));
        bg.setStroke(dp(1), Color.rgb(42, 68, 114));
        card.setBackground(bg);
        return card;
    }

    private LinearLayout.LayoutParams cardLayoutParams() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(14);
        return lp;
    }

    private LinearLayout.LayoutParams buttonMargins() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(8);
        return lp;
    }

    private TextView makeSectionHeader(String text) {
        TextView tv = makeTitle(text, 16);
        tv.setTextColor(Color.rgb(154, 214, 255));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(10);
        tv.setLayoutParams(lp);
        return tv;
    }

    private TextView makeTitle(String text, int sp) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextSize(sp);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setTextColor(Color.WHITE);
        return tv;
    }

    private TextView makeSubtitle(String text, int sp) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextSize(sp);
        tv.setTextColor(Color.rgb(176, 194, 224));
        return tv;
    }

    private Button makePrimaryButton(String text, int color) {
        Button b = new Button(this);
        b.setText(text);
        b.setAllCaps(false);
        b.setTextColor(Color.WHITE);
        b.setTextSize(15);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(color);
        bg.setCornerRadius(dp(12));
        b.setBackground(bg);
        b.setPadding(dp(12), dp(12), dp(12), dp(12));
        return b;
    }

    private Button makeSecondaryButton(String text) {
        Button b = new Button(this);
        b.setText(text);
        b.setAllCaps(false);
        b.setTextColor(Color.rgb(225, 238, 255));
        b.setTextSize(13);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.rgb(30, 48, 84));
        bg.setCornerRadius(dp(10));
        bg.setStroke(dp(1), Color.rgb(66, 98, 152));
        b.setBackground(bg);
        b.setPadding(dp(10), dp(10), dp(10), dp(10));
        return b;
    }

    private GradientDrawable makeRoundedRect(int color, int radiusPx) {
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(color);
        bg.setCornerRadius(radiusPx);
        bg.setStroke(dp(1), Color.rgb(74, 110, 168));
        return bg;
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    private void toast(String msg) {
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show();
    }

    @SuppressWarnings("deprecation")
    private static int[] extractSystemBarInsets(WindowInsets insets) {
        if (Build.VERSION.SDK_INT >= 30) {
            android.graphics.Insets sys = insets.getInsets(WindowInsets.Type.systemBars());
            return new int[]{sys.top, sys.bottom};
        }
        return new int[]{insets.getSystemWindowInsetTop(), insets.getSystemWindowInsetBottom()};
    }
}
