package com.bsgai.clickhouseops.client.clickhouse;

import java.util.List;

public interface ClickHouseSqlExecutor {

    List<ClickHouseRow> query(ClickHouseConnectionTarget target, String requestText);

    int update(ClickHouseConnectionTarget target, String requestText);
}
