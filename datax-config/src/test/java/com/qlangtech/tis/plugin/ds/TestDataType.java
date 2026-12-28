package com.qlangtech.tis.plugin.ds;

import org.junit.Assert;
import org.junit.Test;

import java.sql.Types;

/**
 * @author: 百岁（baisui@qlangtech.com）
 * @create: 2022-02-18 20:22
 **/
public class TestDataType {

    @Test
    public void testDataTypeSerialize() {
        int decimalDigits = 4;
        int columnSize = 20;
        DataType dt = DataType.create(Types.BINARY, "binary", columnSize);
        dt.setDecimalDigits(decimalDigits);

        DataType actual = DataType.ds(dt.getS());

        Assert.assertEquals(dt.getJdbcType(), actual.getJdbcType());
        Assert.assertEquals(columnSize, actual.getColumnSize());
        Assert.assertEquals(decimalDigits, (int) actual.getDecimalDigits());

        dt.setDecimalDigits(null);
        actual = DataType.ds(dt.getS());

        Assert.assertEquals(dt.getJdbcType(), actual.getJdbcType());
        Assert.assertEquals(columnSize, actual.getColumnSize());
        Assert.assertNull("getDecimalDigits must be null", actual.getDecimalDigits());
    }

    /**
     * getTypeDesc() 产出形如 varchar(30) / decimal(30,2) / unsigned int 的列类型描述串：
     * varchar/blob 带 (size)、decimal 带 (precision,scale)、整型族裸类型名、
     * unsigned 是小写前缀式；columnSize/decimalDigits 缺省时回落 DataTypeMeta 默认值。
     */
    @Test
    public void testGetTypeDesc() {

        // varchar：显式长度
        Assert.assertEquals("varchar(30)", DataType.createVarChar(30).getTypeDesc());
        // varchar：未指定长度，回落 DataTypeMeta 中 VARCHAR 默认 columnSize(=32)
        Assert.assertEquals("varchar(32)", new DataType(JDBCTypes.VARCHAR).getTypeDesc());

        // decimal：显式 (precision,scale)
        Assert.assertEquals("decimal(30,2)" //
                , new DataType(JDBCTypes.DECIMAL, 30).setDecimalDigits(2).getTypeDesc());
        // decimal：小数位未指定，回落 meta 默认 0
        Assert.assertEquals("decimal(20,0)", new DataType(JDBCTypes.DECIMAL, 20).getTypeDesc());
        // NUMERIC 与 DECIMAL 同分支
        Assert.assertEquals("decimal(10,2)" //
                , new DataType(JDBCTypes.NUMERIC, 10).setDecimalDigits(2).getTypeDesc());

        // 整型族：裸类型名，不带长度
        Assert.assertEquals("tinyint", new DataType(JDBCTypes.TINYINT).getTypeDesc());
        Assert.assertEquals("smallint", new DataType(JDBCTypes.SMALLINT).getTypeDesc());
        Assert.assertEquals("int", new DataType(JDBCTypes.INTEGER).getTypeDesc());
        Assert.assertEquals("bigint", new DataType(JDBCTypes.BIGINT).getTypeDesc());
        // unsigned：小写前缀式（生产路径：typeName 含 UNSIGNED 时 create 工厂置 unsigned）
        Assert.assertEquals("unsigned int" //
                , DataType.create(Types.INTEGER, "INT UNSIGNED", -1).getTypeDesc());

        // 浮点族：REAL 与 FLOAT 同分支
        Assert.assertEquals("float", new DataType(JDBCTypes.FLOAT).getTypeDesc());
        Assert.assertEquals("float", new DataType(JDBCTypes.REAL).getTypeDesc());
        Assert.assertEquals("double", new DataType(JDBCTypes.DOUBLE).getTypeDesc());

        // 时间族
        Assert.assertEquals("date", new DataType(JDBCTypes.DATE).getTypeDesc());
        Assert.assertEquals("time", new DataType(JDBCTypes.TIME).getTypeDesc());
        Assert.assertEquals("timestamp", new DataType(JDBCTypes.TIMESTAMP).getTypeDesc());

        // bool/bit
        Assert.assertEquals("bit", new DataType(JDBCTypes.BIT).getTypeDesc());
        Assert.assertEquals("bool", new DataType(JDBCTypes.BOOLEAN).getTypeDesc());
        // BINARY 且 typeName=boolean 是 accept() 的特例分支 → bool
        Assert.assertEquals("bool", DataType.create(Types.BINARY, "boolean", 1).getTypeDesc());

        // 二进制族带长度 → blob(size)
        Assert.assertEquals("blob(1000)", new DataType(JDBCTypes.BLOB, 1000).getTypeDesc());
        // BINARY 非 boolean typeName 落入 blob 分支
        Assert.assertEquals("blob(20)", DataType.create(Types.BINARY, "binary", 20).getTypeDesc());

        // 未知类型（OTHER）落 default 分支 → varchar(size)
        Assert.assertEquals("varchar(100)" //
                , new DataType(JDBCTypes.OTHER, "json", 100, false).getTypeDesc());
    }
}
