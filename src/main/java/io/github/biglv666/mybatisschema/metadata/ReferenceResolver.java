package io.github.biglv666.mybatisschema.metadata;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * 字段引用归一化解析：同时兼容 Java 字段名（驼峰）与数据库列名（蛇形/下划线）。
 */
final class ReferenceResolver {

    static final class Match {
        private final String raw;
        private final String normalized;
        private final List<ColumnModel> matches;
        private final List<String> candidates;

        Match(String raw, String normalized, List<ColumnModel> matches, List<String> candidates) {
            this.raw = raw;
            this.normalized = normalized;
            this.matches = Collections.unmodifiableList(new ArrayList<>(matches));
            this.candidates = Collections.unmodifiableList(new ArrayList<>(candidates));
        }

        boolean isUnique() {
            return matches.size() == 1;
        }

        boolean isMissing() {
            return matches.isEmpty();
        }

        boolean isAmbiguous() {
            return matches.size() > 1;
        }

        ColumnModel column() {
            return matches.size() == 1 ? matches.get(0) : null;
        }

        String raw() {
            return raw;
        }

        String normalized() {
            return normalized;
        }

        List<ColumnModel> matches() {
            return matches;
        }

        List<String> candidates() {
            return candidates;
        }

        String candidateText() {
            return candidates.isEmpty() ? "无" : String.join("，", candidates);
        }

        String matchedText() {
            List<String> parts = new ArrayList<>();
            for (ColumnModel column : matches) {
                parts.add(describe(column));
            }
            return String.join("，", parts);
        }
    }

    private ReferenceResolver() {
    }

    static String describe(ColumnModel column) {
        return column.getFieldName() + " -> " + column.getColumnName();
    }

    static Match resolve(List<ColumnModel> columns, String raw) {
        String normalized = NamingStrategies.normalizeReference(raw);
        List<ColumnModel> matches = new ArrayList<>();
        List<String> candidates = new ArrayList<>();
        if (columns != null) {
            for (ColumnModel column : columns) {
                if (column == null) {
                    continue;
                }
                candidates.add(describe(column));
                String byField = NamingStrategies.normalizeReference(column.getFieldName());
                String byColumn = NamingStrategies.normalizeReference(column.getColumnName());
                if (normalized.equals(byField) || normalized.equals(byColumn)) {
                    matches.add(column);
                }
            }
        }
        return new Match(raw, normalized, matches, candidates);
    }

    /**
     * 解析引用并返回错误消息；无法唯一命中时返回 null。
     */
    static ColumnModel resolveOrReport(List<ColumnModel> columns, String raw, String prefix, String usage,
                                       List<String> errors) {
        if (raw == null || raw.trim().isEmpty()) {
            errors.add(prefix + usage + "：字段引用为空，请填写字段名或列名");
            return null;
        }
        Match match = resolve(columns, raw);
        if (match.isUnique()) {
            return match.column();
        }
        if (match.isMissing()) {
            errors.add(prefix + usage + "：引用 '" + raw + "' 归一化为 '" + match.normalized()
                    + "' 后在实体字段中找不到匹配列（候选：" + match.candidateText()
                    + "）；请检查字段名/列名拼写，或确认该字段已标注 @Column 且未被忽略");
            return null;
        }
        errors.add(prefix + usage + "：引用 '" + raw + "' 归一化为 '" + match.normalized()
                + "' 后命中多个列（" + match.matchedText() + "，候选：" + match.candidateText()
                + "）；请修正重复列名或改用能唯一命中的写法");
        return null;
    }
}
