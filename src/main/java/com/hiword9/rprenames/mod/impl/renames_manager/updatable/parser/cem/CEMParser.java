package com.hiword9.rprenames.mod.impl.renames_manager.updatable.parser.cem;

import com.hiword9.rprenames.mod.RPRenames;
import com.hiword9.rprenames.mod.util.PropertiesHelper;
import com.hiword9.rprenames.api.core.rename.Rename;
import com.hiword9.rprenames.mod.impl.rename.CEMRename;
import com.hiword9.rprenames.api.core.renames_manager.RenamesManager;
import com.hiword9.rprenames.api.ext.renames_manager.parser.Parser;
import com.hiword9.rprenames.mod.util.ParserHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.PackLocationInfo;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.util.profiling.ProfilerFiller;
import net.minecraft.world.entity.EntityType;
import java.io.*;
import java.util.*;

import static com.hiword9.rprenames.util.Util.*;

public class CEMParser implements Parser {
    private static final String CEM_PATH = "optifine/cem";
    private static final String OPTIFINE_PATH = "optifine/";
    private static final String RANDOM_PATH = "optifine/random/";
    private static final String RANDOM_ENTITY_PATH = "optifine/random/entity/";
    private static final String MOB_PATH = "optifine/mob/";
    private static final String TEXTURES_PATH = "textures/";
    private static final String TEXTURES_ENTITY_PATH = "textures/entity/";

    private static final String PROP_EXTENSION = ".properties";

    private final Set<String> checked = new HashSet<>();

    public RenamesManager<Rename> renamesManager;

    public CEMParser(RenamesManager<Rename> renamesManager) {
        this.renamesManager = renamesManager;
    }

    // if in any circumstances it is needed to always show cem renames this boolean can be set to true;
    public static boolean ignoreSkip = false;

    public void parse(ResourceManager resourceManager, ProfilerFiller profiler) {
        profiler.push(RPRenames.MOD_ID + ":collecting_cem_renames");

        if (shouldSkipCemRenames()) {
            profiler.pop();
            return;
        }

        checked.clear();
        for (Map.Entry<Identifier, Resource> entry : resourceManager.listResources(CEM_PATH,
                s -> {
                    String path = s.getPath();
                    try {
                        String fileName = path.substring(path.lastIndexOf("/") + 1, path.lastIndexOf("."));
                        if (!path.endsWith(".jem")) return false;
                        return (CEMModels.modelExists(fileName));
                    } catch (Exception e) {
                        return false;
                    }
                }
        ).entrySet()) {
            try {
                Identifier jemId = entry.getKey();
                String path = jemId.getPath();
                String modelName = path.substring(path.lastIndexOf("/") + 1, path.lastIndexOf("."));
                Object json = objFromInputStream(entry.getValue().open());
                if (json == null) continue;

                parseTexturesFromJson(resourceManager, jemId, json, modelName, RANDOM_ENTITY_PATH);

                for (String jpmFileName : pullFieldListFromObj(json, "model")) {
                    String trimmedJpm = jpmFileName.trim();
                    if (!trimmedJpm.endsWith(".jpm")) continue;
                    try {
                        List<Identifier> jpmCandidates = resolveModelPartIds(jemId, trimmedJpm);
                        if (jpmCandidates.isEmpty()) {
                            RPRenames.LOGGER.warn("Invalid CEM model path '{}' in {}", trimmedJpm, jemId);
                            continue;
                        }
                        for (Identifier jpmId : jpmCandidates) {
                            if (parseTextureSourceFile(resourceManager, jpmId, modelName, RANDOM_ENTITY_PATH)) {
                                break;
                            }
                        }
                    } catch (Exception e) {
                        RPRenames.LOGGER.error("Something went wrong while parsing CEM model '{}' from {}", trimmedJpm, jemId, e);
                    }
                }
            } catch (Exception e) {
                RPRenames.LOGGER.error("Something went wrong while parsing CEM Renames", e);
            }
        }

        for (Map.Entry<Identifier, Resource> entry : resourceManager.listResources(CEM_PATH,
                s -> {
                    String path = s.getPath();
                    try {
                        String fileName = path.substring(path.lastIndexOf("/") + 1, path.lastIndexOf("."));
                        if (!path.endsWith(PROP_EXTENSION)) return false;
                        return (CEMModels.modelExists(fileName));
                    } catch (Exception e) {
                        return false;
                    }
                }
        ).entrySet()) {
            try {
                Properties p = new Properties();
                try (InputStream stream = entry.getValue().open()) {
                    p.load(stream);
                }
                var numbers = getModelNumsFromProp(p);
                Identifier propId = entry.getKey();
                String path = propId.getPath();
                String pathWithoutExt = path.substring(0, path.lastIndexOf("."));
                String modelName = pathWithoutExt.substring(pathWithoutExt.lastIndexOf("/") + 1);
                for (String n : numbers) {
                    String suffix = n.equals("1") ? "" : n;
                    Identifier jemId = Identifier.tryBuild(propId.getNamespace(), pathWithoutExt + suffix + ".jem");
                    if (jemId == null) {
                        RPRenames.LOGGER.warn("Invalid CEM model number '{}' in {}", n, propId);
                        continue;
                    }
                    try {
                        parseTextureSourceFile(resourceManager, jemId, modelName, MOB_PATH);
                    } catch (Exception e) {
                        RPRenames.LOGGER.error("Something went wrong while parsing CEM model {}", jemId, e);
                    }
                }
            } catch (Exception e) {
                RPRenames.LOGGER.error("Something went wrong while parsing CEM Renames", e);
            }
        }

        for (CEMModels.ModelData modelData : CEMModels.data) {
            for (String texture : modelData.textures()) {
                try {
                    parseRawPropertyFile(resourceManager, RANDOM_ENTITY_PATH, texture, modelData.mob());
                    parseRawPropertyFile(resourceManager, MOB_PATH, texture, modelData.mob());
                } catch (Exception e) {
                    RPRenames.LOGGER.error("Something went wrong while parsing CEM Renames", e);
                }
            }
        }
        checked.clear();

        profiler.pop();
    }

    private void parseRawPropertyFile(ResourceManager resourceManager, String texturePath, String texture, EntityType<?> entityType) throws IOException {
        Identifier identifier = Identifier.fromNamespaceAndPath(Identifier.DEFAULT_NAMESPACE, texturePath + texture + PROP_EXTENSION);
        Optional<Resource> optionalResource = resourceManager.getResource(identifier);
        if (optionalResource.isEmpty()) {
            identifier = Identifier.fromNamespaceAndPath(Identifier.DEFAULT_NAMESPACE, texturePath + getLastPathPart(texture) + PROP_EXTENSION);
            optionalResource = resourceManager.getResource(identifier);
            if (optionalResource.isEmpty()) return;
        }
        Resource resource = optionalResource.get();

        PackLocationInfo pack = resource.source().location();
        String path = ParserHelper.getFullPathFromIdentifier(pack.id(), identifier);
        if (checked.contains(path)) return;

        propertiesToRenameMob(
                ParserHelper.getPropFromResource(resource),
                pack,
                path,
                entityType
        );
    }

    private boolean parseTextureSourceFile(ResourceManager resourceManager, Identifier sourceId, String fileName, String preferredTexturePath) throws IOException {
        Optional<Resource> optionalResourceSource = resourceManager.getResource(sourceId);
        if (optionalResourceSource.isEmpty()) return false;

        Object json = objFromInputStream(optionalResourceSource.get().open());
        if (json == null) return true;

        parseTexturesFromJson(resourceManager, sourceId, json, fileName, preferredTexturePath);
        return true;
    }

    private void parseTexturesFromJson(ResourceManager resourceManager, Identifier sourceId, Object json, String fileName, String preferredTexturePath) throws IOException {
        var textures = new LinkedHashSet<>(pullFieldListFromObj(json, "texture"));
        if (textures.isEmpty()) return;

        CEMModels.ModelData modelData = CEMModels.find(fileName);
        if (modelData == null) return;

        for (String rawTexture : textures) {
            List<Identifier> propCandidates = resolveTexturePropertyIds(sourceId, rawTexture, preferredTexturePath);
            if (propCandidates.isEmpty()) {
                RPRenames.LOGGER.warn("Invalid CEM texture path '{}' in {}", rawTexture, sourceId);
                continue;
            }

            for (Identifier propId : propCandidates) {
                Optional<Resource> optionalResourceProp = resourceManager.getResource(propId);
                if (optionalResourceProp.isEmpty()) continue;

                Resource resourceProp = optionalResourceProp.get();
                PackLocationInfo pack = resourceProp.source().location();
                String path = ParserHelper.getFullPathFromIdentifier(pack.id(), propId);
                checked.add(path);

                propertiesToRenameMob(
                        ParserHelper.getPropFromResource(resourceProp),
                        pack,
                        path,
                        modelData.mob()
                );
                break;
            }
        }
    }

    private void propertiesToRenameMob(Properties p, PackLocationInfo pack, String path, EntityType<?> entityType) {
        ArrayList<String> skins = new ArrayList<>();
        for (String s : p.stringPropertyNames()) {
            if (!s.startsWith("name.")) continue;

            String nameIndex = s.substring(5);

            String skin = p.getProperty("skins." + nameIndex);
            if (skins.contains(skin)) continue;
            skins.add(skin);

            String name = PropertiesHelper.getFirstName(p.getProperty(s), path);
            if (name == null) continue;

            String namePattern = findPropName(p, nameIndex);
            path = path.replaceAll("\\\\", "/");

            Rename itemRename = null;
            var alreadyExist = renamesManager.getRenames(CEMRename.DEFAULT_MOB_ITEM);

            var renameNameOnly = new Rename(Component.nullToEmpty(name), CEMRename.DEFAULT_MOB_ITEM);
            for (var r : alreadyExist) {
                if (r.baseEquals(renameNameOnly)) {
                    itemRename = r;
                    break;
                }
            }

            var rename = new CEMRename(
                    name,
                    pack,
                    path,
                    namePattern,
                    entityType,
                    p,
                    itemRename
            );

            boolean contained = false;
            for (Rename r : alreadyExist) {
                if (r instanceof CEMRename cemRename
                        && Objects.equals(name, cemRename.getName().getString())
                        && Objects.equals(entityType, cemRename.getEntity())
                ) contained = true;
            }
            if (!contained) {
                if (itemRename != null) {
                    renamesManager.removeRename(CEMRename.DEFAULT_MOB_ITEM, itemRename);
                }
                renamesManager.addRename(rename);
            }
        }
    }

    private static String findPropName(Properties properties, String nameIndex) {
        if (properties == null || nameIndex == null) return null;
        Set<String> propertyNames = properties.stringPropertyNames();
        for (String s : propertyNames) {
            if (s.startsWith("name." + nameIndex)) {
                return properties.getProperty(s);
            }
        }
        return null;
    }


    private static List<String> getModelNumsFromProp(Properties models) {
        ArrayList<String> numbers = new ArrayList<>();
        try {
            for (String p : models.stringPropertyNames()) {
                if (!p.startsWith("models.")) continue;
                String num = models.getProperty(p);
                if (num == null) continue;
                for (String token : num.trim().split("\\s+")) {
                    if (!token.isEmpty() && !numbers.contains(token)) {
                        numbers.add(token);
                    }
                }
            }
        } catch (Exception e) {
            RPRenames.LOGGER.error("Something went wrong while parsing CEM Renames", e);
        }
        return numbers;
    }

    private static List<String> pullFieldListFromObj(Object obj, String field) {
        if (obj == null) return List.of();

        var resultList = new ArrayList<String>();
        pullFieldListFromObj(obj, field, resultList);
        return resultList;
    }

    private static void pullFieldListFromObj(Object node, String field, List<String> resultList) {
        if (node instanceof Map<?, ?> map) {
            for (Map.Entry<?, ?> entry : map.entrySet()) {
                Object value = entry.getValue();
                if (field.equals(entry.getKey())) {
                    if (value instanceof String s && !s.isBlank()) {
                        resultList.add(s);
                    }
                } else {
                    pullFieldListFromObj(value, field, resultList);
                }
            }
        } else if (node instanceof List<?> list) {
            for (Object value : list) {
                pullFieldListFromObj(value, field, resultList);
            }
        }
    }

    private static Object objFromInputStream(InputStream inputStream) {
        try (var reader = new InputStreamReader(inputStream)) {
            return GSON.fromJson(reader, Object.class);
        } catch (Exception e) {
            RPRenames.LOGGER.error("Something went wrong while parsing CEM Renames", e);
        }
        return null;
    }

    private static String getLastPathPart(String path) {
        return path.substring(path.lastIndexOf("/") + 1);
    }

    private static List<Identifier> resolveModelPartIds(Identifier sourceId, String rawModelPath) {
        String modelPath = rawModelPath.trim();
        if (modelPath.isEmpty()) return List.of();

        if (modelPath.indexOf(Identifier.NAMESPACE_SEPARATOR) >= 0) {
            Identifier parsed = Identifier.tryParse(modelPath);
            return (parsed == null || parsed.getPath().isEmpty()) ? List.of() : List.of(parsed);
        }

        if (modelPath.startsWith("~/")) {
            String rel = modelPath.substring(2);
            if (rel.isEmpty()) return List.of();
            LinkedHashSet<Identifier> candidates = new LinkedHashSet<>();
            addIfValid(candidates, Identifier.DEFAULT_NAMESPACE, OPTIFINE_PATH + rel);
            addIfValid(candidates, sourceId.getNamespace(), OPTIFINE_PATH + rel);
            return List.copyOf(candidates);
        }

        String sourceDir = getParentDirectory(sourceId.getPath());
        if (modelPath.startsWith("./")) {
            String rel = stripLeadingDotSlashes(modelPath);
            if (rel.isEmpty()) return List.of();
            Identifier parsed = Identifier.tryBuild(sourceId.getNamespace(), sourceDir + rel);
            return parsed == null ? List.of() : List.of(parsed);
        }

        LinkedHashSet<Identifier> candidates = new LinkedHashSet<>();
        if (!modelPath.contains("/")) {
            addIfValid(candidates, sourceId.getNamespace(), sourceDir + modelPath);
            addIfValid(candidates, Identifier.DEFAULT_NAMESPACE, CEM_PATH + "/" + modelPath);
        } else {
            addIfValid(candidates, sourceId.getNamespace(), modelPath);
            addIfValid(candidates, sourceId.getNamespace(), sourceDir + modelPath);
            addIfValid(candidates, Identifier.DEFAULT_NAMESPACE, CEM_PATH + "/" + modelPath);
        }
        return List.copyOf(candidates);
    }

    private static List<Identifier> resolveTexturePropertyIds(Identifier sourceId, String rawTexturePath, String preferredTexturePath) {
        String texture = rawTexturePath.trim();
        if (texture.endsWith(".png")) {
            texture = texture.substring(0, texture.length() - 4);
        }
        if (texture.isEmpty()) return List.of();

        String fallbackTexturePath = preferredTexturePath.equals(RANDOM_ENTITY_PATH) ? MOB_PATH : RANDOM_ENTITY_PATH;
        LinkedHashSet<Identifier> candidates = new LinkedHashSet<>();

        if (texture.indexOf(Identifier.NAMESPACE_SEPARATOR) >= 0) {
            Identifier textureId = Identifier.tryParse(texture);
            if (textureId == null || textureId.getPath().isEmpty()) return List.of();
            addPropertyCandidatesForTexture(candidates, textureId.getNamespace(), textureId.getPath(), preferredTexturePath, fallbackTexturePath);
            return List.copyOf(candidates);
        }

        if (texture.startsWith("~/")) {
            String rel = texture.substring(2);
            if (rel.isEmpty()) return List.of();
            addIfValid(candidates, Identifier.DEFAULT_NAMESPACE, OPTIFINE_PATH + rel + PROP_EXTENSION);
            addIfValid(candidates, sourceId.getNamespace(), OPTIFINE_PATH + rel + PROP_EXTENSION);
            return List.copyOf(candidates);
        }

        String sourceDir = getParentDirectory(sourceId.getPath());
        if (texture.startsWith("./")) {
            String rel = stripLeadingDotSlashes(texture);
            if (rel.isEmpty()) return List.of();
            addIfValid(candidates, sourceId.getNamespace(), sourceDir + rel + PROP_EXTENSION);
            addIfValid(candidates, sourceId.getNamespace(), preferredTexturePath + rel + PROP_EXTENSION);
            addIfValid(candidates, sourceId.getNamespace(), fallbackTexturePath + rel + PROP_EXTENSION);
            return List.copyOf(candidates);
        }

        if (!texture.contains("/")) {
            addIfValid(candidates, sourceId.getNamespace(), preferredTexturePath + texture + PROP_EXTENSION);
            addIfValid(candidates, sourceId.getNamespace(), fallbackTexturePath + texture + PROP_EXTENSION);
            addIfValid(candidates, sourceId.getNamespace(), sourceDir + texture + PROP_EXTENSION);
            return List.copyOf(candidates);
        }

        Identifier textureId = Identifier.tryBuild(Identifier.DEFAULT_NAMESPACE, texture);
        if (textureId == null || textureId.getPath().isEmpty()) return List.of();
        addPropertyCandidatesForTexture(candidates, textureId.getNamespace(), textureId.getPath(), preferredTexturePath, fallbackTexturePath);
        return List.copyOf(candidates);
    }

    private static void addPropertyCandidatesForTexture(
            Set<Identifier> candidates,
            String namespace,
            String texturePath,
            String preferredTexturePath,
            String fallbackTexturePath
    ) {
        if (texturePath.startsWith(TEXTURES_ENTITY_PATH)) {
            String relative = texturePath.substring(TEXTURES_ENTITY_PATH.length());
            if (relative.isEmpty()) return;
            addIfValid(candidates, namespace, preferredTexturePath + relative + PROP_EXTENSION);
            addIfValid(candidates, namespace, fallbackTexturePath + relative + PROP_EXTENSION);
        } else if (texturePath.startsWith(TEXTURES_PATH)) {
            String relative = texturePath.substring(TEXTURES_PATH.length());
            if (relative.isEmpty()) return;
            addIfValid(candidates, namespace, RANDOM_PATH + relative + PROP_EXTENSION);
            addIfValid(candidates, namespace, MOB_PATH + relative + PROP_EXTENSION);
        } else if (texturePath.startsWith(OPTIFINE_PATH)) {
            addIfValid(candidates, namespace, texturePath + PROP_EXTENSION);
        } else {
            addIfValid(candidates, namespace, preferredTexturePath + texturePath + PROP_EXTENSION);
            addIfValid(candidates, namespace, fallbackTexturePath + texturePath + PROP_EXTENSION);
            addIfValid(candidates, namespace, texturePath + PROP_EXTENSION);
        }
    }

    private static void addIfValid(Set<Identifier> target, String namespace, String path) {
        Identifier id = Identifier.tryBuild(namespace, path);
        if (id != null) {
            target.add(id);
        }
    }

    private static String getParentDirectory(String path) {
        int lastSlash = path.lastIndexOf('/');
        return lastSlash >= 0 ? path.substring(0, lastSlash + 1) : "";
    }

    private static String stripLeadingDotSlashes(String path) {
        String result = path;
        while (result.startsWith("./")) {
            result = result.substring(2);
        }
        return result;
    }

    private static boolean shouldSkipCemRenames() {
        if (ignoreSkip) return false;
        return config().ignoreCEM;
    }
}
