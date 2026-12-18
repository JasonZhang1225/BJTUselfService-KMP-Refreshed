package team.bjtuss.bjtuselfservice.shared.feature.publicdata

/**
 * 公开数据源原型阶段的脱敏 fixture，与仓库文件 `docs/public-data/public-data.v1.fixture.json` 逐字一致。
 *
 * 原型不部署远端静态托管或 Worker，默认由 [FixturePublicDataSourceFetcher] 提供这份 JSON；
 * 将来接入真实地址时只需替换 fetcher，解析与缓存逻辑不变。fixture 只含示例文本与 `example.invalid` 链接，
 * 不含任何真实账号、通知或校历数据。
 */
internal const val PUBLIC_DATA_FIXTURE_V1_ETAG: String = "\"public-data-fixture-v1\""

internal val PUBLIC_DATA_FIXTURE_V1_JSON: String = """
{
  "version": 1,
  "updatedAt": 1797552000000,
  "revision": "2026-12-18-fixture-1",
  "origin": "community",
  "announcements": [
    {
      "id": "fixture-announcement-1",
      "title": "【示例】期末考试周日程提醒",
      "body": "这是一条脱敏示例公告，用于本地演示公告解析与展示，不代表学校实际通知。",
      "publishedAt": "2026-12-16T09:00:00+08:00",
      "expiresAt": "2027-01-10",
      "url": "https://example.invalid/notices/fixture-1"
    },
    {
      "id": "fixture-announcement-2",
      "title": "【示例】寒假离校与返校安排",
      "body": "请以学校官网和辅导员通知为准；本条目仅用于演示公开数据源的读取与展示。",
      "publishedAt": "2026-12-17T15:30:00+08:00",
      "expiresAt": "2027-02-20",
      "url": "https://example.invalid/notices/fixture-2"
    }
  ],
  "holidays": [
    {
      "date": "2027-01-01",
      "name": "元旦",
      "kind": "holiday",
      "note": "示例：放假安排以学校通知为准"
    },
    {
      "date": "2027-01-16",
      "name": "寒假开始（示例）",
      "kind": "holiday",
      "note": "示例条目，非真实校历"
    },
    {
      "date": "2027-02-22",
      "name": "春季学期开学（示例）",
      "kind": "school_event",
      "note": "示例条目，非真实校历"
    },
    {
      "date": "2027-02-28",
      "name": "调休上班（示例）",
      "kind": "makeup",
      "note": "示例条目，仅演示调休标记"
    }
  ]
}
""".trimIndent()
