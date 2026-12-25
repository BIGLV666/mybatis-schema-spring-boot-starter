package io.github.biglv666.mybatisschema.data;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.biglv666.mybatisschema.enums.SqlType;
import io.github.biglv666.mybatisschema.metadata.ColumnModel;
import io.github.biglv666.mybatisschema.metadata.TableModel;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Arrays;
import org.junit.jupiter.api.Test;

class InsertSqlBuilderTest {

    private static TableModel table() {
        List<ColumnModel> cols = List.of(
                TestFixtures.plain("id", "id", Long.class, SqlType.BIGINT, 0, 0, 0, false),
                TestFixtures.plain("code", "code", String.class, SqlType.VARCHAR, 32, 0, 0, false),
                TestFixtures.plain("amount", "amount", BigDecimal.class, SqlType.DECIMAL, 0, 10, 2, true));
        return TestFixtures.table(SqlTypeHolder.class, "item", cols);
    }

    static class SqlTypeHolder {
    }

    private static List<List<RowValue>> rows() {
        List<List<RowValue>> rows = new ArrayList<>();
        rows.add(List.of(RowValue.of(1L), RowValue.of("a"), RowValue.defaultValue()));
        rows.add(List.of(RowValue.of(2L), RowValue.nullValue(), RowValue.of(new BigDecimal("3.50"))));
        return rows;
    }

    @Test
    void buildsParameterizedMultiRowInsertWithDefaultKeyword() {
        TableModel table = table();
        InsertSqlBuilder builder = new InsertSqlBuilder(TestFixtures.DIALECT);
        List<InsertSqlBuilder.InsertBatch> batches = builder.build(table, table.getColumns(), rows(), 500);
        assertEquals(1, batches.size());
        InsertSqlBuilder.InsertBatch batch = batches.get(0);
        assertEquals("INSERT INTO `item` (`id`, `code`, `amount`) VALUES (?, ?, DEFAULT), (?, ?, ?)",
                batch.getSql());
        assertEquals(Arrays.asList(1L, "a", 2L, null, new BigDecimal("3.50")), batch.getParameters());
        assertEquals(2, batch.getRowCount());
        assertEquals(0, batch.getStartRowIndex());
    }

    @Test
    void chunksByBatchSizeAndKeepsParameterOrder() {
        TableModel table = table();
        List<List<RowValue>> rows = new ArrayList<>();
        for (int i = 1; i <= 5; i++) {
            rows.add(List.of(RowValue.of((long) i), RowValue.of("n" + i), RowValue.nullValue()));
        }
        InsertSqlBuilder builder = new InsertSqlBuilder(TestFixtures.DIALECT);
        List<InsertSqlBuilder.InsertBatch> batches = builder.build(table, table.getColumns(), rows, 2);
        assertEquals(3, batches.size());
        assertEquals(2, batches.get(0).getRowCount());
        assertEquals(0, batches.get(0).getStartRowIndex());
        assertEquals(2, batches.get(1).getRowCount());
        assertEquals(2, batches.get(1).getStartRowIndex());
        assertEquals(1, batches.get(2).getRowCount());
        assertEquals(4, batches.get(2).getStartRowIndex());
        assertEquals("INSERT INTO `item` (`id`, `code`, `amount`) VALUES (?, ?, ?), (?, ?, ?)",
                batches.get(0).getSql());
        assertEquals(Arrays.asList(1L, "n1", null, 2L, "n2", null), batches.get(0).getParameters());
        assertEquals(Arrays.asList(5L, "n5", null), batches.get(2).getParameters());
    }

    @Test
    void omitsColumnsNotProvidedAndHandlesEmptyInputs() {
        TableModel table = table();
        List<ColumnModel> noId = List.of(table.getColumns().get(1), table.getColumns().get(2));
        List<List<RowValue>> rows = List.of(List.of(RowValue.of("x"), RowValue.defaultValue()));
        InsertSqlBuilder builder = new InsertSqlBuilder(TestFixtures.DIALECT);
        List<InsertSqlBuilder.InsertBatch> batches = builder.build(table, noId, rows, 10);
        assertEquals(1, batches.size());
        assertEquals("INSERT INTO `item` (`code`, `amount`) VALUES (?, DEFAULT)", batches.get(0).getSql());
        assertEquals(List.of("x"), batches.get(0).getParameters());

        assertTrue(builder.build(table, table.getColumns(), List.of(), 10).isEmpty());

        List<InsertSqlBuilder.InsertBatch> emptyColumns = builder.build(table, List.of(),
                List.of(List.of(), List.of()), 10);
        assertEquals(1, emptyColumns.size());
        assertEquals("INSERT INTO `item` () VALUES (), ()", emptyColumns.get(0).getSql());
        assertTrue(emptyColumns.get(0).getParameters().isEmpty());
    }

    @Test
    void buildsFromValidatedRows() {
        TableModel table = table();
        DataChangeDefinition def = new DataChangeDefinition(1, "d", "seed:x", SqlTypeHolder.class,
                ArrayList::new);
        ValidatedRows validated = new ValidatedRows(def, table, table.getColumns(), rows(),
                List.of(true, true));
        InsertSqlBuilder builder = new InsertSqlBuilder(TestFixtures.DIALECT);
        List<InsertSqlBuilder.InsertBatch> batches = builder.build(validated, 1);
        assertEquals(2, batches.size());
        assertEquals("INSERT INTO `item` (`id`, `code`, `amount`) VALUES (?, ?, DEFAULT)",
                batches.get(0).getSql());
        assertEquals("INSERT INTO `item` (`id`, `code`, `amount`) VALUES (?, ?, ?)",
                batches.get(1).getSql());
        assertEquals("d", def.getDescription());
    }

    @Test
    void checksumIsStableAndSensitiveToContentChanges() {
        TableModel table = table();
        String checksum = InsertSqlBuilder.checksum(table, table.getColumns(), rows());
        assertEquals(64, checksum.length());
        assertEquals(checksum, InsertSqlBuilder.checksum(table, table.getColumns(), rows()));

        // 批大小不影响校验和（build 分块不参与 checksum 输入）
        List<InsertSqlBuilder.InsertBatch> small = new InsertSqlBuilder(TestFixtures.DIALECT)
                .build(table, table.getColumns(), rows(), 1);
        List<InsertSqlBuilder.InsertBatch> large = new InsertSqlBuilder(TestFixtures.DIALECT)
                .build(table, table.getColumns(), rows(), 500);
        assertEquals(2, small.size());
        assertEquals(1, large.size());
        assertEquals(checksum, InsertSqlBuilder.checksum(table, table.getColumns(), rows()));

        List<List<RowValue>> changedValue = new ArrayList<>();
        changedValue.add(List.of(RowValue.of(1L), RowValue.of("b"), RowValue.defaultValue()));
        changedValue.add(List.of(RowValue.of(2L), RowValue.nullValue(), RowValue.of(new BigDecimal("3.50"))));
        assertNotEquals(checksum, InsertSqlBuilder.checksum(table, table.getColumns(), changedValue));

        // NULL 参数与 DEFAULT 关键字不同
        List<List<RowValue>> changedDefault = new ArrayList<>();
        changedDefault.add(List.of(RowValue.of(1L), RowValue.of("a"), RowValue.nullValue()));
        changedDefault.add(List.of(RowValue.of(2L), RowValue.nullValue(), RowValue.of(new BigDecimal("3.50"))));
        assertNotEquals(checksum, InsertSqlBuilder.checksum(table, table.getColumns(), changedDefault));

        // 列清单变化
        List<ColumnModel> reordered = List.of(table.getColumns().get(1), table.getColumns().get(0),
                table.getColumns().get(2));
        List<List<RowValue>> reorderedRows = new ArrayList<>();
        reorderedRows.add(List.of(RowValue.of("a"), RowValue.of(1L), RowValue.defaultValue()));
        reorderedRows.add(List.of(RowValue.nullValue(), RowValue.of(2L), RowValue.of(new BigDecimal("3.50"))));
        assertNotEquals(checksum, InsertSqlBuilder.checksum(table, reordered, reorderedRows));

        // BigDecimal 标度变化视为内容变化（1.20 vs 1.2）
        List<List<RowValue>> scaleRows = new ArrayList<>();
        scaleRows.add(List.of(RowValue.of(1L), RowValue.of("a"), RowValue.of(new BigDecimal("1.20"))));
        List<List<RowValue>> scaleRows2 = new ArrayList<>();
        scaleRows2.add(List.of(RowValue.of(1L), RowValue.of("a"), RowValue.of(new BigDecimal("1.2"))));
        assertNotEquals(InsertSqlBuilder.checksum(table, table.getColumns(), scaleRows),
                InsertSqlBuilder.checksum(table, table.getColumns(), scaleRows2));
    }

    @Test
    void checksumChangesWhenRowOrderChanges() {
        TableModel table = table();
        List<List<RowValue>> rows = rows();
        List<List<RowValue>> reversed = List.of(rows.get(1), rows.get(0));
        assertNotEquals(InsertSqlBuilder.checksum(table, table.getColumns(), rows),
                InsertSqlBuilder.checksum(table, table.getColumns(), reversed));
    }
}
