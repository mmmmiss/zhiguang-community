# 知光 · 图文知识分享社区

一个面向**大学生与技术学习者**的图文知识社区：发布「知文」、按标签与全文检索发现内容、围绕单篇内容做 AI 问答。

> **来源说明**：本项目参考同济大学 **zhiguang** 项目的实现（原仓库 [G-Pegasus/zhiguang_be](https://github.com/G-Pegasus/zhiguang_be)），用于个人学习与工程实践，不用于商业用途。仓库中的部署脚本、压测方案、缺陷修复与本文档为本人补充；如原作者认为不妥，请联系删除。

---

## 一、面向人群

18–30 岁的知识型用户：大学生、职场新人、技术学习者。

他们的共同行为是「边学边记、愿意分享、习惯在手机上看图文」，但不希望为了发一篇笔记去学排版工具。

## 二、解决的问题

| 问题 | 具体表现 | 本项目的做法 |
|---|---|---|
| 笔记难沉淀、难检索 | 内容散落在备忘录、网盘、聊天记录，找不到也搜不出 | 结构化发布 + 标签过滤 + ES 全文检索与联想 |
| 热点内容下互动写压力集中 | 点赞/收藏/关注直接打数据库，行锁竞争、计数失真 | 位图存事实 + Kafka 异步聚合 + 定长结构汇总 |
| 长文阅读成本高 | 用户只想知道「这篇讲什么、跟我问题相关吗」 | AI 摘要 + 单篇知文 RAG 问答（SSE 流式） |

## 三、功能

- **认证**：手机/邮箱验证码、密码登录、JWT 双令牌（RS256 + Redis 刷新令牌白名单，支持即时撤销）
- **发布**：渐进式发布（草稿 → 内容确认 → 元数据 → 发布），OSS 预签名直传，AI 生成摘要
- **Feed**：Caffeine + Redis 片段缓存 + DB 三级读链路，热 key 探测，单飞锁防击穿
- **互动**：点赞 / 收藏 / 关注，位图幂等 + 异步计数
- **搜索**：关键词检索、标签过滤、`search_after` 深分页、前缀联想
- **AI**：单篇知文 RAG 问答，流式输出

## 四、技术栈

后端 `Java 21` · `Spring Boot 3.2` · `Spring Security` · `MyBatis` · `MySQL 8` · `Redis` · `Redisson` · `Kafka` · `Canal` · `Elasticsearch 9` · `Caffeine` · `Spring AI`
前端 `React 18` · `TypeScript` · `Vite`

## 五、核心设计

### 1. 计数：位图做事实，定长结构做汇总

点赞/收藏不直接改数据库计数，而是：

```
用户动作 → Lua 原子 SETBIT（位图 = 唯一事实）→ 仅状态翻转才产出事件
        → Kafka → 消费端聚合到 Hash 桶 → 1s 定时折叠进 20 字节定长结构
读计数 → 按字节偏移取段，O(1)，不落库
```

- **幂等**：`GETBIT` 判断状态，重复点赞不产生增量
- **可纠偏**：汇总结构异常时，用 `BITCOUNT` 从位图重算
- **代价**：秒级最终一致（这是主动的取舍）

### 2. Feed：三级缓存 + 热 key 探测 + 单飞锁

- 整页缓存拆成 `ids` 列表、`item` 片段、`hasMore` 软缓存，按小时槽分片避免整点集中失效
- 自研 60s / 10s 固定分段滑窗热 key 探测，按热度分级延长 TTL（最高 +120s），叠加 0~30s 随机抖动抗雪崩
- 同页并发回源用单飞锁收敛为一个，其余线程锁内二次查缓存直接返回

### 3. 关注关系：Outbox + Canal 一主多从

同事务只写 `following` 表与 `outbox` 表，Canal 订阅 binlog 投递 Kafka，异步维护粉丝表、用户计数、列表缓存；消费端用 Redis 去重键保证 at-least-once 下的幂等。

### 4. 搜索：相关性 + 业务权重 + 稳定深分页

`multi_match(title^3, body)` 宽召回 + `function_score` 融合 `log1p(点赞/浏览)`；`search_after` 五级复合排序保证深分页稳定；`completion suggester` 做前缀联想。

## 六、压测数据（本机单实例）

JMeter，单机部署（MySQL / Redis / Kafka / ES 同机），**均为本地实测，非线上数据**。

| 场景 | 并发 | 结果 |
|---|---|---|
| 点赞/取消交替 20s | 50 | 81,646 请求，**4,097 req/s**，P50 4ms，**P95 29ms**，P99 39ms，0 错误；全程 **MySQL 计数写入 0 次** |
| 搜索 20s（2,003 文档） | 50 | 10,931 请求，**547 req/s**，avg 86.9ms，**P95 113ms**，P99 207ms，0 错误 |
| 深分页（`search_after`） | 1 | 第 1 页 33ms、第 100 页 32ms，**深度无衰减** |

## 七、本人在原实现上做的改动

| 改动 | 位置 | 证据 |
|---|---|---|
| 热 key 探测器并发丢计数 | `HotKeyDetector`：`int[]` → `AtomicIntegerArray` | 对照实验：8 线程 16 万次，原实现只记到 30,398（丢 81%），修复后精确 160,000 |
| 热 key 探测器内存无界增长 | `HotKeyDetector`：轮转时回收整窗零访问的 key | 新增单测 `idleKeysAreEvictedAfterFullWindow` |
| Kafka 毒丸消息阻塞分区 | `CounterAggregationConsumer`：反序列化移入 try，失败跳过并留痕 | 编译 + 单测通过 |
| 部署与压测 | 环境编排、JMeter 脚本、结果分析 | `tools/`、压测章节 |

> 尝试过但**未采纳**的改动：把搜索里逐条查 Redis 点赞状态改成 pipeline 批量（往返 40 → 1）。压测显示端到端没有可测差异——Redis `GETBIT` 服务端仅 0.25µs/次，瓶颈不在此。如果 Redis 跨机房部署，40×RTT 才是真问题。

## 八、快速开始

### 1. 依赖

MySQL 8、Redis、Kafka（KRaft）、Elasticsearch 9，以及 JDK 21。

### 2. 生成本地 JWT 密钥（不入库）

```bash
java tools/GenKeys.java backend/src/main/resources/keys
```

### 3. 初始化数据库

```bash
mysql -uroot -p < backend/db/schema.sql
```

### 4. 配置外部密钥（可选，仅 AI / 上传功能需要）

```bash
export DEEPSEEK_API_KEY=your_key
export OSS_ACCESS_KEY_ID=your_id
export OSS_ACCESS_KEY_SECRET=your_secret
export OSS_BUCKET=your_bucket
```

未配置时，除 AI 摘要与 OSS 直传外的功能均可正常使用。

### 5. 启动

```bash
cd backend
mvn clean package -DskipTests
java -jar target/zhiguang-1.0-SNAPSHOT.jar
```

```bash
cd frontend
npm install
npm run dev
```

后端 `:8080`，前端 `:5173`（Vite 已配置 `/api` 代理）。

## 九、目录结构

```
backend/          Spring Boot 后端
  src/main/java/com/tongji/
    auth/         认证与令牌
    counter/      计数（位图 + 聚合 + 定长结构）
    knowpost/     知文发布与 Feed
    relation/     关注关系 / Outbox
    search/       ES 检索与索引
    llm/          RAG 与摘要
  db/schema.sql
frontend/         React + Vite 前端
tools/            脚本（密钥生成等）
```

---

## 声明

本项目仅用于学习与技术交流。原项目版权归其作者所有；本仓库中的密钥均已移除，请勿将演示密钥用于生产环境。
