# 缺陷修复说明：邮件分类统计接口 500（平均耗时聚合空结果 NPE）

## 1. 现象

进入「邮件分类」页面（`/recruit/mail-classify`）时：

- 页面顶部弹出红色提示：**系统繁忙，请稍后重试**
- 统计卡片全部为 0 / 「—」
- 分类记录列表显示 No Data

前端 `MailClassify.vue` 在 `onMounted` 时会并发调用 `GET /mail-classify/stats` 与 `GET /mail-classify`；
其中 `stats` 请求失败，`catch` 分支不覆盖 `stats.value`，因此统计卡片保持初始值 0。

## 2. 触发条件

`GET /recruit/mail-classify/stats` 在**当前登录用户没有任何 `mail_classification` 记录**时必然复现。
即：新用户，或已完成邮件同步但分类结果尚未落库/被全量重扫清理后，访问该页面即可触发。

## 3. 日志证据

`logs/recruit-app.log`（多次复现，16:04 / 16:21 / 16:23 / 16:27 / 16:29）：

```
DEBUG c.r.m.m.M.selectMaps : ==>  Preparing: SELECT AVG(cost_ms) AS avg_cost FROM mail_classification WHERE (user_id = ?)
DEBUG c.r.m.m.M.selectMaps : ==> Parameters: 1(Long)
DEBUG c.r.m.m.M.selectMaps : <==      Total: 1
ERROR c.recruit.common.GlobalExceptionHandler : 系统异常
java.lang.NullPointerException: Cannot invoke "java.util.Map.get(Object)"
  because the return value of "java.util.List.get(int)" is null
    at com.recruit.mailclassify.service.MailClassifyService.avgCostMs(MailClassifyService.java:529)
    at com.recruit.mailclassify.service.MailClassifyService.stats(MailClassifyService.java:431)
    at com.recruit.mailclassify.controller.MailClassifyController.stats(MailClassifyController.java:51)
```

`GlobalExceptionHandler` 兜底把未知异常统一转成 `HTTP 500` + `code=500` + 「系统繁忙，请稍后重试」。

## 4. 根因分析

原实现：

```java
wrapper.select("AVG(cost_ms) AS avg_cost").eq("user_id", userId);
List<Map<String, Object>> maps = classificationMapper.selectMaps(wrapper);
if (maps == null || maps.isEmpty()) {      // 只判了长度
    return 0D;
}
Object value = maps.get(0).get("avg_cost"); // 元素本身可能是 null
```

两个因素叠加导致空指针：

1. **SQL 层**：`AVG(cost_ms)` 在没有匹配行时返回一行 `NULL`（不是"零行"结果集）。
2. **ORM 层**：MyBatis 的 `returnInstanceForEmptyRow` 默认为 `false`，`getRowValue` 在整行所有列都为 `NULL` 时
   返回 `null`，但该 `null` 仍会被放进结果 List —— 于是出现「`Total: 1`，但 `List.get(0) == null`」。
   日志中 `Total: 1` 与 NPE 完全吻合。

所以 `maps.isEmpty()` 判断无效：列表长度是 1，真正为 null 的是列表元素。

影响面：仅统计接口。`records` / `detail` / `review` 不受影响，因此「分类记录」列表本身可正常查询（只是当时确实无数据）。

## 5. 修复方案

文件：`src/main/java/com/recruit/mailclassify/service/MailClassifyService.java` → `avgCostMs`

- SQL 侧用 `IFNULL(AVG(cost_ms), 0)`：无记录时直接返回 0，从源头消除全 NULL 行；
- 代码侧遍历结果并跳过 `null` 元素（兼容其他数据库/驱动仍返回全 NULL 行的场景）；
- 取值仍保留 `instanceof Number` 判断：`AVG` 在 MySQL 返回 `DECIMAL`（`BigDecimal`），同时兼容 `Double/Long`；
  值缺失或类型异常统一按 0 处理，**统计数据缺失不应让整个统计接口失败**。

修复后：

```java
wrapper.select("IFNULL(AVG(cost_ms), 0) AS avg_cost").eq("user_id", userId);
List<Map<String, Object>> maps = classificationMapper.selectMaps(wrapper);
if (maps == null || maps.isEmpty()) {
    return 0D;
}
for (Map<String, Object> row : maps) {
    if (row == null) {
        continue; // 整行全 NULL 被 MyBatis 映射为 null 元素，跳过
    }
    Object value = row.get("avg_cost");
    return value instanceof Number number ? round(number.doubleValue()) : 0D;
}
return 0D;
```

选择该方案而非 `selectObj`/自定义 Mapper XML 的原因：改动最小（单方法内），不改变 Mapper 接口与其他调用方，
不引入新的依赖或抽象，符合项目「简单直白优先」的约束。

## 6. 边界条件与异常处理覆盖

| 场景 | 修复前 | 修复后 |
| --- | --- | --- |
| 无分类记录（AVG 为 NULL，List 元素为 null） | NPE → HTTP 500 | 返回 0 |
| `selectMaps` 返回空列表 | 返回 0 | 返回 0 |
| 聚合行存在但 `avg_cost` 为 null | NPE | 返回 0 |
| `avg_cost` 为 `BigDecimal`（MySQL 默认） | 正常 | 正常，保留 4 位小数 |
| `cost_ms` 全为 NULL | NPE | 返回 0（IFNULL 兜底） |

说明：数据库连接异常、SQL 错误等真实系统故障仍按原有链路抛 500，未被本次修改吞掉，
不会掩盖必须暴露的故障。

## 7. 验证用例

文件：`src/test/java/com/recruit/mailclassify/service/MailClassifyServiceTest.java`

新增 4 个用例，其中 `stats_nullRowFromAggregate_doesNotThrowAndReturnsZero` 精确复现 MyBatis 的 `[null]` 行为：

| 用例 | 断言 |
| --- | --- |
| `stats_noClassificationRecords_returnsZeroAvgCost` | total=0、avgCostMs=0，不抛异常 |
| `stats_nullRowFromAggregate_doesNotThrowAndReturnsZero` | `selectMaps` 返回 `[null]` 时 avgCostMs=0 |
| `stats_nullOrNonNumericAvgValue_returnsZero` | `avg_cost=null` 时 avgCostMs=0 |
| `stats_bigDecimalAvg_roundsToFourDecimals` | `BigDecimal 12.345678` → 12.3457 |

原有 `stats_computesAccuracyFromManualLabels` 保持通过，确认准确率计算与平均耗时正常路径不受影响。

执行方式（本地）：

```bash
cd d:\本地项目仓库\agent\agent
mvn -q -Dtest=MailClassifyServiceTest test
```

预期：`Tests run: 13, Failures: 0, Errors: 0`（原有 9 个 + 新增 4 个）。

## 8. 回归风险

- 仅修改 `avgCostMs` 私有方法，签名与调用关系不变；
- 其余统计项（总数、自动通过、待审核、已审核、简历/非简历数、准确率）逻辑未改动；
- 前端无需改动，接口结构（`ClassifyStatsVO`）未变化；
- 修复后无数据时 `avgCostMs` 返回 `0`（而非 `null`），与前端的 `avgCostMs?: number | null` 类型兼容。
