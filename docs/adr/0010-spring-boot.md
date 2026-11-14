# 后端使用 Spring Boot

HTTP API、账号权限、入库和转码调度都在 Spring Boot 中实现。领域边界不因为换一个 Java 框架而改变，第一版就固定在这一套上。

## Considered Options

- 其他 Java 框架：账号、目录和后台作业仍是同一套边界，换框架只增加一套没有收益的基础设施。
