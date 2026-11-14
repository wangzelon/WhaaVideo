# 主库使用 PostgreSQL

目录、文件、账号、来源和执行结果放在 PostgreSQL。目录层级，以及同一来源下的地址唯一，用数据库约束保证。

## Considered Options

- MySQL：也能存这些表。PostgreSQL 把树和地址唯一放进约束，应用层少一条可以绕过的检查。
