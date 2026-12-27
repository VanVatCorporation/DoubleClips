package com.vanvatcorporation.doubleclips;


import com.vanvatcorporation.doubleclips.i18n.I18n;
import android.content.Context;
import android.content.res.AssetManager;
import android.net.Uri;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Android adapter for the plain-Java animation classes: finds the animation files and gives them to
 * {@link ClipAnimationLoader} / {@link ClipAnimationPacks}.
 *
 * Bundled animations live in {@code src/main/assets/animations/in/*.json} ("in" animations) and
 * {@code animations/out/*.json} ("out" animations); the folder a file is in must match the direction it
 * declares. Installed packs live in {@code <app files>/animation_packs/<packId>/}.
 * Everything else (parsing, validation, the registry, pack handling) is plain Java, so the desktop port only
 * needs its own small version of this class.
 */
public final class ClipAnimationAssets {

    public static final String ASSET_DIR = "animations";
    public static final String PACKS_DIR = "animation_packs";

    private static boolean builtInsLoaded = false;
    private static boolean packsLoaded = false;

    private ClipAnimationAssets() {}

    /** Loads the bundled animations, then the installed packs. Idempotent; this is what the app calls. */
    public static synchronized List<String> loadAll(Context context) {
        List<String> problems = new ArrayList<>(loadBuiltIns(context));
        problems.addAll(loadInstalledPacks(context));
        return problems;
    }

    public static File packsDir(Context context) {
        return new File(context.getFilesDir(), PACKS_DIR);
    }

    /** One bundled file waiting to be loaded. */
    private static final class Pending {
        final String path;       // asset path, e.g. animations/in/unfold.json
        final String label;      // for messages, e.g. in/unfold.json
        final ClipAnimation.Direction expected;

        Pending(String path, String label, ClipAnimation.Direction expected) {
            this.path = path;
            this.label = label;
            this.expected = expected;
        }
    }

    /**
     * Loads every bundled animation into the registry. Safe to call as often as you like (it only does
     * the work once it has found the folders). Returns human-readable problems, one per bad file - an empty
     * list means everything loaded. A bad file never stops the others from loading.
     */
    public static synchronized List<String> loadBuiltIns(Context context) {
        List<String> errors = new ArrayList<>();
        if (builtInsLoaded) return errors;
        errors.addAll(loadTransitionStyles(context));
        errors.addAll(loadEffectStyles(context));
        errors.addAll(AssetLibrary.loadInstalledEffects(context)); // effects downloaded from the Assets tab

        AssetManager assets = context.getAssets();
        List<Pending> pending = new ArrayList<>();
        try {
            String[] root = assets.list(ASSET_DIR);
            if (root != null) {
                for (String n : root) {
                    if (n.endsWith(".json")) {
                        errors.add(n + ": put animation files in " + ASSET_DIR + "/in/ or " + ASSET_DIR + "/out/ - not loaded");
                    }
                }
            }
            for (ClipAnimation.Direction dir : ClipAnimation.Direction.values()) {
                String folder = ASSET_DIR + "/" + dir.json;
                String[] names = assets.list(folder);
                if (names == null) continue;
                Arrays.sort(names);
                for (String n : names) {
                    if (n.endsWith(".json")) pending.add(new Pending(folder + "/" + n, dir.json + "/" + n, dir));
                }
            }
        } catch (IOException e) {
            errors.add("can't list assets/" + ASSET_DIR + ": " + e.getMessage());
            return errors;
        }
        if (pending.isEmpty()) {
            errors.add("assets/" + ASSET_DIR + "/in and /out are missing or empty - no animations available");
            return errors;
        }

        // Files are independent except "mirrorOf" ones, which need their base registered first (an "out"
        // animation often mirrors an "in" one). Rather than work out an order, keep retrying the ones that
        // were only waiting on a base until a whole pass makes no progress.
        boolean progress = true;
        while (!pending.isEmpty() && progress) {
            progress = false;
            List<Pending> stillPending = new ArrayList<>();
            for (Pending p : pending) {
                try {
                    ClipAnimationLoader.register(readAsset(assets, p.path), p.label, true, p.expected);
                    progress = true;
                } catch (ClipAnimationLoader.FormatException e) {
                    if (e.missingMirrorBase) {
                        stillPending.add(p);
                    } else {
                        errors.add(e.getMessage()); // permanently bad: report once, don't retry
                        progress = true;
                    }
                } catch (IOException e) {
                    errors.add(p.label + ": can't read file: " + e.getMessage());
                    progress = true;
                }
            }
            pending = stillPending;
        }
        for (Pending p : pending) errors.add(p.label + ": its \"mirrorOf\" animation was never loaded");
        errors.addAll(loadTextAnimations(assets)); // after the animations they use

        builtInsLoaded = true;
        return errors;
    }

    /** The bundled text animations ({@code assets/animations/text/*.json}); a bad file is reported and skipped. */
    private static List<String> loadTextAnimations(AssetManager assets) {
        List<String> errors = new ArrayList<>();
        String folder = ASSET_DIR + "/" + SharedPackage.TEXT_FOLDER;
        try {
            String[] names = assets.list(folder);
            if (names == null) return errors;
            Arrays.sort(names);
            for (String n : names) {
                if (!n.endsWith(".json")) continue;
                String label = SharedPackage.TEXT_FOLDER + "/" + n;
                try {
                    SharedPackage.registerBuiltInText(readAsset(assets, folder + "/" + n), label);
                } catch (ClipAnimationLoader.FormatException e) {
                    errors.add(e.getMessage());
                } catch (IOException e) {
                    errors.add(label + ": can't read file: " + e.getMessage());
                }
            }
        } catch (IOException e) {
            errors.add("can't list assets/" + folder + ": " + e.getMessage());
        }
        return errors;
    }

    private static boolean effectStylesLoaded = false;

    /**
     * Loads the bundled data-driven effect styles ({@code assets/animations/effects/*.json}) into
     * {@link EffectStyleLoader}. Idempotent; a bad file is reported and skipped, never fatal.
     */
    public static synchronized List<String> loadEffectStyles(Context context) {
        List<String> errors = new ArrayList<>();
        if (effectStylesLoaded) return errors;
        AssetManager assets = context.getAssets();
        String folder = ASSET_DIR + "/" + EffectStyleLoader.ASSET_FOLDER;
        try {
            String[] names = assets.list(folder);
            if (names != null) {
                Arrays.sort(names);
                for (String n : names) {
                    if (!n.endsWith(".json")) continue;
                    String label = EffectStyleLoader.ASSET_FOLDER + "/" + n;
                    try {
                        EffectStyleLoader.register(readAsset(assets, folder + "/" + n), label);
                    } catch (ClipAnimationLoader.FormatException e) {
                        errors.add(e.getMessage());
                    } catch (IOException e) {
                        errors.add(label + ": can't read file: " + e.getMessage());
                    }
                }
            }
        } catch (IOException e) {
            errors.add("can't list assets/" + folder + ": " + e.getMessage());
        }
        effectStylesLoaded = true;
        return errors;
    }

    private static boolean transitionStylesLoaded = false;

    /**
     * Loads the bundled data-driven transition styles ({@code assets/animations/transitions/*.json}) into
     * {@link TransitionStyleLoader}. Idempotent; a bad file is reported and skipped, never fatal.
     */
    public static synchronized List<String> loadTransitionStyles(Context context) {
        List<String> errors = new ArrayList<>();
        if (transitionStylesLoaded) return errors;
        AssetManager assets = context.getAssets();
        String folder = ASSET_DIR + "/" + TransitionStyleLoader.ASSET_FOLDER;
        try {
            String[] names = assets.list(folder);
            if (names != null) {
                Arrays.sort(names);
                for (String n : names) {
                    if (!n.endsWith(".json")) continue;
                    String label = TransitionStyleLoader.ASSET_FOLDER + "/" + n;
                    try {
                        TransitionStyleLoader.register(readAsset(assets, folder + "/" + n), label);
                    } catch (ClipAnimationLoader.FormatException e) {
                        errors.add(e.getMessage());
                    } catch (IOException e) {
                        errors.add(label + ": can't read file: " + e.getMessage());
                    }
                }
            }
        } catch (IOException e) {
            errors.add("can't list assets/" + folder + ": " + e.getMessage());
        }
        transitionStylesLoaded = true;
        return errors;
    }

    /** Loads the installed animation packs (after the built-ins). Idempotent; installs/removals keep the registry current themselves. */
    public static synchronized List<String> loadInstalledPacks(Context context) {
        if (packsLoaded) return new ArrayList<>();
        loadBuiltIns(context); // pack ids are checked against the built-ins
        packsLoaded = true;
        List<String> problems = new ArrayList<>(ClipAnimationPacks.loadInstalled(packsDir(context)));
        problems.addAll(SharedPackage.loadInstalled(packagesDir(context))); // after the packs: a package may use their animations
        return problems;
    }

    /** Where installed shared packages (one .json each, see {@link SharedPackage}) are kept. */
    public static File packagesDir(Context context) {
        return new File(new File(context.getFilesDir(), "assets"), "packages");
    }

    /** Installs a shared package .json; throws FormatException with a message fit to show. */
    public static synchronized SharedPackage.Info importPackage(Context context, String json) throws ClipAnimationLoader.FormatException {
        loadAll(context);
        return SharedPackage.install(json, packagesDir(context));
    }

    /** Installs the animation pack .zip the user picked. Throws a PackException whose message is fit to show. */
    public static synchronized ClipAnimationPacks.InstallResult importPack(Context context, Uri uri)
            throws ClipAnimationPacks.PackException {
        loadAll(context); // so the new pack is checked against everything already installed
        try (InputStream in = context.getContentResolver().openInputStream(uri)) {
            if (in == null) throw new ClipAnimationPacks.PackException(I18n.t("Couldn't open that file."));
            return ClipAnimationPacks.install(packsDir(context), in);
        } catch (IOException e) {
            throw new ClipAnimationPacks.PackException(I18n.f("Couldn't read that file: %s", e.getMessage()));
        }
    }

    /**
     * The package bundle (.zip from a package project, see {@link CreatorProject}) the user picked: installed and returned, or null
     * when the file is not a bundle (it may be an animation pack). Throws FormatException (message fit to show) for a bad package.
     */
    public static synchronized SharedPackage.Info tryImportBundle(Context context, android.net.Uri uri) throws ClipAnimationLoader.FormatException {
        File temp = new File(context.getCacheDir(), "bundle-import.zip");
        try (InputStream in = context.getContentResolver().openInputStream(uri); java.io.OutputStream out = new java.io.FileOutputStream(temp)) {
            if (in == null) return null;
            byte[] buf = new byte[64 * 1024];
            int n;
            long total = 0;
            while ((n = in.read(buf)) > 0) {
                total += n;
                if (total > 8L * SharedPackage.MAX_CHARS) return null;   // far larger than any package: let the pack importer judge it
                out.write(buf, 0, n);
            }
        } catch (IOException e) {
            return null;
        }
        try {
            if (!CreatorProject.isBundle(temp)) return null;
            loadAll(context);
            return SharedPackage.install(CreatorProject.readBundlePackage(temp), packagesDir(context));
        } finally {
            //noinspection ResultOfMethodCallIgnored
            temp.delete();
        }
    }

    public static synchronized List<ClipAnimationPacks.PackInfo> installedPacks(Context context) {
        loadAll(context);
        return ClipAnimationPacks.listInstalled(packsDir(context));
    }

    public static synchronized void removePack(Context context, String packId) throws ClipAnimationPacks.PackException {
        loadAll(context);
        ClipAnimationPacks.uninstall(packsDir(context), packId);
    }

    private static String readAsset(AssetManager assets, String path) throws IOException {
        try (InputStream in = assets.open(path)) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            // read one byte past the limit so an oversized file is rejected by the loader, not truncated into valid JSON
            int limit = ClipAnimationLoader.MAX_JSON_CHARS * 4 + 1;
            while ((n = in.read(buf)) > 0) {
                out.write(buf, 0, n);
                if (out.size() > limit) break;
            }
            return new String(out.toByteArray(), StandardCharsets.UTF_8);
        }
    }
}
