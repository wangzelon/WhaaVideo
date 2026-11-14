# 第一版一个 Spring Boot 进程

API、爬取和转码都在同一个 Spring Boot 进程里。爬取和转码是后台作业。PostgreSQL 和对象存储分开部署。一个组织的入库量不值得先拆成爬虫服务和转码服务。

## Considered Options

- API、爬取、转码分成独立服务：边界要提前做成网络调用，本地排障和部署都会变重。第一版需要分开扩容时再拆。
