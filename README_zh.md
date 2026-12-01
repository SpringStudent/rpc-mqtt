[English](README.md) | [中文](README_zh.md)

#### 基于Mqtt协议的rpc框架

* 无需注册中心（依赖mqtt broker）
* 基于json传输报文
* 请求按路由键（routeKey）隔离主题，支持定点调用与随机负载均衡调用
* 回执按调用端实例隔离（reply topic），多调用端互不串台
* 消费方可以不依赖提供方jar
* 消费方和提供方网络可隔离
* 提供方不要求必须实现接口
* 可扩展的责任链支持

#### 架构图

![architecture](diagram.png)

#### 与dubbo、grpc、motan、等rpc框架的区别

dubbo侧重于内网跨服务之间调用，rpc-mqtt则侧重于不同网络服务之间的调用。

#### 使用场景说明

当一个局域网内的服务需要访问另一个局域网中的客户端程序时，若两者网络无法直接互通，则无法通过Dubbo进行RPC调用，同时客户端程序不具备公网IP地址，导致无法通过HTTP协议发起调用，此时可借助公网部署的MQTT Broker，通过rpc-mqtt实现跨网络的程序调用。

#### 使用指导

首先你需要一个mqtt broker, 代码可参考rpc-mqtt-demo;

#### 路由与上下文约定

* 提供方配置 `routeKey`，只订阅 `rpc/mqtt/req/{routeKey}`；调用方配置 `replyTopicPrefix`，订阅 `rpc/mqtt/res/{replyTopicPrefix}` 收自己的回执，多实例互不干扰。
* **`routeKey` 必须全局唯一**。MQTT 会把同一 topic 的消息复制投递给所有订阅者，若多个提供方共用同一个 `routeKey`，一次请求会被它们全部执行（副作用重复），调用方只采用最先到达的那份回执。框架无法在协议层阻止，只能在检测到冲突时输出 error 日志。
* `RpcMqttContext` 的 `attributes` 与报文共用同一个 Map：提供方在业务方法里写入的内容会随响应回传给调用方，因此**只能放可被 JSON 序列化的对象**（字符串、数字、Map/List、普通 JavaBean）。放入数据源、连接等对象会导致发布响应时序列化失败，整次调用退化成 invoke error。

#### 其他想法

可以基于mqtt broker的发布-订阅模式，做服务治理的工作；

* 比如消费方订阅管理配置的topic比如'rpc/mqtt/req/config',可以往该topic发送指定某个服务下线的payload,消费方接受到服务下线payload后，将不在调用该服务。
* 在比如还可以在该topic动态发布服务提供方的权重的payload，服务消费方接受到payload,解析得到服务提供方的权重，调用服务的时候根据权重做调用。
* 另外还可以根据服务提供方的routeKey扩展做路由策略，比如在调用时配置mvel表达式，当routeKey满足mvel表达式指定条件时才会进行调用