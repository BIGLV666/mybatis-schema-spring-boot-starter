package io.github.biglv666.mybatisschema.script;

import io.github.biglv666.mybatisschema.config.MybatisSchemaException;
import io.github.biglv666.mybatisschema.config.MybatisSchemaProperties;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;

/**
 * 版本号与 SQL 脚本扫描：同时包含配置目录与 classpath 下的 db/migration。
 */
public class VersionResolver {

    private static final Pattern SCRIPT_NAME = Pattern.compile("^V(\\d+)__(.+)\\.sql$");
    private static final String CLASSPATH_PATTERN = "classpath*:db/migration/V*__*.sql";

    private final Path scriptDirectory;

    public VersionResolver(MybatisSchemaProperties properties) {
        this(properties.getScriptLocation());
    }

    public VersionResolver(String scriptLocation) {
        this.scriptDirectory = resolveDirectory(scriptLocation);
    }

    private static Path resolveDirectory(String raw) {
        if (raw == null || raw.trim().isEmpty()) {
            throw new MybatisSchemaException("[配置错误] mybatis.schema.script-location 不能为空");
        }
        String value = raw.trim();
        if (value.startsWith("classpath:")) {
            throw new MybatisSchemaException("[配置错误] mybatis.schema.script-location 必须为可写文件目录（支持 file: 前缀或直接路径），"
                    + "不支持 classpath:：" + raw);
        }
        try {
            if (value.startsWith("file:")) {
                String rest = value.substring("file:".length());
                if (rest.startsWith("//")) {
                    return Paths.get(URI.create("file:" + rest)).toAbsolutePath().normalize();
                }
                return Paths.get(rest).toAbsolutePath().normalize();
            }
            return Paths.get(value).toAbsolutePath().normalize();
        } catch (RuntimeException ex) {
            throw new MybatisSchemaException("[配置错误] mybatis.schema.script-location 路径非法：'" + raw + "'", ex);
        }
    }

    public Path getScriptDirectory() {
        return scriptDirectory;
    }

    /**
     * 扫描到的 SQL 文件信息。
     */
    public static class ScriptFile {
        private final int version;
        private final String filename;
        private final String content;
        private final boolean fromConfigDirectory;
        private final Path path;

        public ScriptFile(int version, String filename, String content,
                          boolean fromConfigDirectory, Path path) {
            this.version = version;
            this.filename = filename;
            this.content = content;
            this.fromConfigDirectory = fromConfigDirectory;
            this.path = path;
        }

        public int getVersion() {
            return version;
        }

        public String getFilename() {
            return filename;
        }

        public String getContent() {
            return content;
        }

        public boolean isFromConfigDirectory() {
            return fromConfigDirectory;
        }

        public Path getPath() {
            return path;
        }
    }

    /**
     * 扫描配置目录与 classpath 下的脚本文件；同名时配置目录优先，classpath 相同内容去重。
     */
    public List<ScriptFile> scanFiles() {
        Map<String, ScriptFile> byName = new LinkedHashMap<>();
        for (ScriptFile file : scanConfigDirectory()) {
            byName.put(file.getFilename(), file);
        }
        for (ScriptFile file : scanClasspath()) {
            ScriptFile existing = byName.get(file.getFilename());
            if (existing == null) {
                byName.put(file.getFilename(), file);
            }
        }
        List<ScriptFile> files = new ArrayList<>(byName.values());
        files.sort(Comparator.comparingInt(ScriptFile::getVersion).thenComparing(ScriptFile::getFilename));
        return files;
    }

    private List<ScriptFile> scanConfigDirectory() {
        List<ScriptFile> files = new ArrayList<>();
        if (!Files.isDirectory(scriptDirectory)) {
            return files;
        }
        try (var stream = Files.list(scriptDirectory)) {
            stream.filter(Files::isRegularFile).forEach(path -> {
                String filename = path.getFileName().toString();
                Matcher matcher = SCRIPT_NAME.matcher(filename);
                if (!matcher.matches()) {
                    return;
                }
                try {
                    String content = Files.readString(path, StandardCharsets.UTF_8);
                    int version = parseVersion(matcher.group(1), filename);
                    files.add(new ScriptFile(version, filename, content, true, path));
                } catch (IOException ex) {
                    throw new MybatisSchemaException("[脚本读取失败] 无法读取 SQL 文件："
                            + path + "，原因：" + ex.getMessage(), ex);
                }
            });
        } catch (IOException ex) {
            throw new MybatisSchemaException("[脚本读取失败] 无法扫描 SQL 目录："
                    + scriptDirectory + "，原因：" + ex.getMessage(), ex);
        }
        return files;
    }

    private List<ScriptFile> scanClasspath() {
        List<ScriptFile> files = new ArrayList<>();
        PathMatchingResourcePatternResolver resolver = new PathMatchingResourcePatternResolver();
        try {
            Resource[] resources = resolver.getResources(CLASSPATH_PATTERN);
            for (Resource resource : resources) {
                String filename = resource.getFilename();
                if (filename == null) {
                    continue;
                }
                Matcher matcher = SCRIPT_NAME.matcher(filename);
                if (!matcher.matches()) {
                    continue;
                }
                try (InputStream in = resource.getInputStream()) {
                    String content = new String(in.readAllBytes(), StandardCharsets.UTF_8);
                    int version = parseVersion(matcher.group(1), filename);
                    files.add(new ScriptFile(version, filename, content, false, null));
                } catch (IOException ex) {
                    throw new MybatisSchemaException("[脚本读取失败] 无法读取 classpath SQL 文件："
                            + filename + "，原因：" + ex.getMessage(), ex);
                }
            }
        } catch (IOException ex) {
            throw new MybatisSchemaException("[脚本读取失败] 无法扫描 classpath:db/migration："
                    + ex.getMessage(), ex);
        }
        return files;
    }

    private int parseVersion(String digitText, String filename) {
        try {
            int version = Integer.parseInt(digitText);
            if (version < 1) {
                throw new NumberFormatException("版本必须 >= 1");
            }
            return version;
        } catch (NumberFormatException ex) {
            throw new MybatisSchemaException("[脚本读取失败] SQL 文件名版本号非法：" + filename + "（版本号必须为正整数）");
        }
    }

    /** 扫描配置目录与 classpath 中的最大版本号；没有文件时返回 0。 */
    public int maxFileVersion() {
        int max = 0;
        for (ScriptFile file : scanFiles()) {
            max = Math.max(max, file.getVersion());
        }
        return max;
    }

    /**
     * 计算下一个版本号：max(history SCHEMA 版本, 配置目录与 classpath 已有 V{n} 文件) + 1。
     */
    public int nextVersion(Collection<Integer> historySchemaVersions) {
        int max = maxFileVersion();
        if (historySchemaVersions != null) {
            for (Integer version : historySchemaVersions) {
                if (version != null) {
                    max = Math.max(max, version);
                }
            }
        }
        return max + 1;
    }

    /** 按文件名精确查找已扫描脚本。 */
    public ScriptFile findByFilename(String filename) {
        for (ScriptFile file : scanFiles()) {
            if (file.getFilename().equals(filename)) {
                return file;
            }
        }
        return null;
    }

    /** 配置目录中版本号大于已执行最大版本的待执行脚本（按版本升序）。 */
    public List<ScriptFile> pendingConfigFiles(int maxAppliedVersion) {
        List<ScriptFile> pending = new ArrayList<>();
        for (ScriptFile file : scanConfigDirectory()) {
            if (file.getVersion() > maxAppliedVersion) {
                pending.add(file);
            }
        }
        pending.sort(Comparator.comparingInt(ScriptFile::getVersion));
        return pending;
    }
}
