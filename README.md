[English](README.md) | [中文](README_zh.md)

#### RPC Framework Based on the MQTT Protocol

* No need for a registration center(depending on mqtt broker)
* Uses JSON for message transmission
* Requests are isolated by route key, supporting both targeted calls and random load-balanced calls
* Replies are isolated per consumer instance (reply topic), so multiple consumers never cross-talk
* Consumers do not need to rely on the provider's JAR
* Consumer and provider networks can be isolated
* Providers are not required to implement interfaces
* Extensible responsibility chain support

#### Architecture

![architecture](diagram.png)

#### Differences from RPC frameworks such as dubbo, grpc, motan, etc.

Dubbo focuses on cross-service calls within an intranet, while RPC-MQTT emphasizes calls between services across different networks.

#### Use Case Explanation

When a service within one local area network (LAN) needs to access a client program in another LAN, if the two networks
cannot directly communicate, RPC calls via Dubbo become unfeasible. Additionally, if the client program lacks a public
IP address, sending http request is also impossible. In such scenarios, a publicly deployed MQTT
Broker can be utilized to enable cross-network program invocation through rpc-mqtt.

#### Usage Guide

First, you need an MQTT broker. The code can refer to rpc-mqtt-demo.

#### Routing and context conventions

* A provider sets `routeKey` and only subscribes to `rpc/mqtt/req/{routeKey}`; a consumer sets `replyTopicPrefix` and subscribes to `rpc/mqtt/res/{replyTopicPrefix}` for its own replies, so multiple consumers never interfere with each other.
* **`routeKey` must be globally unique.** MQTT copies a message to every subscriber of the same topic, so if several providers share one `routeKey`, every one of them executes the request (duplicated side effects) while the consumer only takes the earliest reply. The framework cannot prevent this at the protocol level; it only logs an error when a conflict is detected.
* The `attributes` of `RpcMqttContext` is the very same Map carried by the message: whatever a provider writes in a business method is sent back to the consumer with the response. Only **JSON-serializable** values (strings, numbers, Map/List, plain JavaBeans) may be stored there. Putting datasources, connections or similar objects makes serializing the response fail and turns the whole call into an invoke error.

#### Other Ideas

It is possible to use the publish-subscribe model of the MQTT broker to perform service governance.

For example, the consumer can subscribe to a management configuration topic, such as rpc/mqtt/req/config. A payload
indicating that a specific service is offline can be sent to this topic. After receiving the service offline payload,
the consumer will no longer call that service. Additionally, the service provider’s weight can be dynamically published
in the same topic. When the consumer receives the payload, it can parse the weight of the service provider and make
calls accordingly based on the weight. Additionally, routing strategies can be extended based on the service provider's
routeKey, such as configuring an MVEL expression during the call. The call will only be made if the routeKey meets the 
conditions specified by the MVEL expression.
