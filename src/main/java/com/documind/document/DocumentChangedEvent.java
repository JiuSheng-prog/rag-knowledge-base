package com.documind.document;

/**
 * 文档数据发生变更（上传、删除、示例导入）时发布的领域事件，用于在事务提交后让检索索引失效。
 */
public record DocumentChangedEvent() {
}
