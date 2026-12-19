(() => {
    'use strict';

    const API = '/api';
    const MAX_FILE_BYTES = 10 * 1024 * 1024;
    const ALLOWED_EXTENSIONS = ['txt', 'md', 'pdf'];
    const EXAMPLE_QUESTIONS = [
        '年假有多少天？',
        '报销发票需要在多久内提交？',
        '出差住宿标准是多少？',
        '密码设置有哪些要求？'
    ];
    const ANSWER_MODE_LABELS = {
        OFFLINE: '离线回答',
        LLM: 'LLM 回答',
        OFFLINE_FALLBACK: '离线降级'
    };

    const state = {
        health: null,
        documents: [],
        documentsLoading: true,
        documentsError: null,
        documentsBusy: false,
        deletingIds: new Set(),
        conversations: [],
        conversationsError: null,
        currentConversationId: null,
        messages: [],
        sending: false,
        creatingConversation: false,
        loadingHistory: false
    };

    const dom = {};
    let dragDepth = 0;

    document.addEventListener('DOMContentLoaded', init);

    async function init() {
        cacheDom();
        buildExamples();
        bindEvents();
        renderDocuments();
        updateComposerState();
        await Promise.allSettled([
            loadHealth(),
            initializeDocuments(),
            initializeConversations()
        ]);
    }

    function cacheDom() {
        dom.modeChip = document.getElementById('modeChip');
        dom.modeLabel = document.getElementById('modeLabel');
        dom.dropZone = document.getElementById('dropZone');
        dom.fileInput = document.getElementById('fileInput');
        dom.uploadButton = document.getElementById('uploadButton');
        dom.demoButton = document.getElementById('demoButton');
        dom.uploadStatus = document.getElementById('uploadStatus');
        dom.documentList = document.getElementById('documentList');
        dom.documentCount = document.getElementById('documentCount');
        dom.conversationSelect = document.getElementById('conversationSelect');
        dom.newConversationButton = document.getElementById('newConversationButton');
        dom.chatScroll = document.getElementById('chatScroll');
        dom.messageList = document.getElementById('messageList');
        dom.welcome = document.getElementById('welcome');
        dom.welcomeExamples = document.getElementById('welcomeExamples');
        dom.exampleStrip = document.getElementById('exampleStrip');
        dom.exampleChips = document.getElementById('exampleChips');
        dom.chatError = document.getElementById('chatError');
        dom.askForm = document.getElementById('askForm');
        dom.questionInput = document.getElementById('questionInput');
        dom.charCount = document.getElementById('charCount');
        dom.sendButton = document.getElementById('sendButton');
        dom.toastRegion = document.getElementById('toastRegion');
    }

    function el(tag, className, text) {
        const element = document.createElement(tag);
        if (className) {
            element.className = className;
        }
        if (text !== undefined && text !== null) {
            element.textContent = text;
        }
        return element;
    }

    /* -------------------------------------------------------
       Network
       ------------------------------------------------------- */

    class ApiError extends Error {
        constructor(message, status, code, fieldErrors) {
            super(message);
            this.name = 'ApiError';
            this.status = status;
            this.code = code;
            this.fieldErrors = fieldErrors;
        }
    }

    async function apiFetch(path, options = {}) {
        let response;
        try {
            response = await fetch(path, options);
        } catch (error) {
            throw new ApiError('无法连接到服务，请确认后端已启动后重试。', 0, 'NETWORK_ERROR');
        }
        if (response.status === 204) {
            return null;
        }
        const contentType = response.headers.get('content-type') || '';
        let data = null;
        if (contentType.includes('application/json')) {
            data = await response.json().catch(() => null);
        } else {
            const text = await response.text().catch(() => '');
            data = text ? { message: text } : null;
        }
        if (!response.ok) {
            const message = data && typeof data.message === 'string' && data.message
                ? data.message
                : `请求失败（HTTP ${response.status}）`;
            throw new ApiError(message, response.status, data ? data.code : null, data ? data.fieldErrors : null);
        }
        return data;
    }

    function readableError(error) {
        if (!(error instanceof Error)) {
            return '操作失败，请稍后重试。';
        }
        const fieldErrors = error.fieldErrors;
        if (fieldErrors && typeof fieldErrors === 'object') {
            const details = Object.values(fieldErrors).filter(value => typeof value === 'string' && value);
            if (details.length > 0) {
                return `${error.message}：${details.join('；')}`;
            }
        }
        return error.message || '操作失败，请稍后重试。';
    }

    /* -------------------------------------------------------
       Health & mode chip
       ------------------------------------------------------- */

    async function loadHealth() {
        try {
            const health = await apiFetch(`${API}/health`);
            if (!health || typeof health !== 'object') {
                throw new Error('健康检查返回格式不正确');
            }
            state.health = health;
            const llmOnline = Boolean(health.llmConfigured) && health.answerMode === 'LLM';
            if (llmOnline) {
                dom.modeChip.dataset.mode = 'llm';
                dom.modeLabel.textContent = `LLM 在线 · ${health.llmModel || '已配置'}`;
            } else if (health.answerMode === 'OFFLINE') {
                dom.modeChip.dataset.mode = 'offline';
                dom.modeLabel.textContent = '离线模式 · 无需 API Key';
            } else {
                dom.modeChip.dataset.mode = 'unknown';
                dom.modeLabel.textContent = '服务状态待确认';
            }
            dom.modeChip.title = `向量化：${health.embeddingProvider || '未知'} · 版本 ${health.version || '1.0.0'}`;
        } catch (error) {
            state.health = null;
            dom.modeChip.dataset.mode = 'error';
            dom.modeLabel.textContent = '服务状态未知';
            dom.modeChip.title = readableError(error);
        }
    }

    /* -------------------------------------------------------
       Documents
       ------------------------------------------------------- */

    async function initializeDocuments() {
        state.documentsLoading = true;
        state.documentsError = null;
        renderDocuments();
        try {
            await fetchDocuments();
        } catch (error) {
            state.documentsError = readableError(error);
        } finally {
            state.documentsLoading = false;
            renderDocuments();
        }
    }

    async function fetchDocuments() {
        const documents = await apiFetch(`${API}/documents`);
        state.documents = Array.isArray(documents) ? documents : [];
        state.documentsError = null;
    }

    async function retryDocuments() {
        if (state.documentsLoading) {
            return;
        }
        state.documentsLoading = true;
        state.documentsError = null;
        renderDocuments();
        try {
            await fetchDocuments();
        } catch (error) {
            state.documentsError = readableError(error);
        } finally {
            state.documentsLoading = false;
            renderDocuments();
        }
    }

    function renderDocuments() {
        dom.documentList.replaceChildren();
        const count = state.documents.length;
        if (state.documentsLoading && count === 0) {
            dom.documentCount.textContent = '…';
        } else if (state.documentsError && count === 0) {
            dom.documentCount.textContent = '— 篇';
        } else {
            dom.documentCount.textContent = `${count} 篇`;
        }

        if (state.documentsLoading && count === 0) {
            dom.documentList.append(documentState('正在读取知识库…', null, null));
            return;
        }
        if (state.documentsError && count === 0) {
            dom.documentList.append(
                documentState('知识库读取失败', state.documentsError, {
                    label: '重试',
                    onClick: retryDocuments,
                    className: 'button button-quiet'
                }, true)
            );
            return;
        }
        if (count === 0) {
            dom.documentList.append(
                documentState('知识库还是空的', '加载内置示例，或上传第一份企业制度文档。', {
                    label: '加载内置示例',
                    onClick: importDemoDocuments,
                    className: 'button button-quiet'
                }, false)
            );
            return;
        }
        if (state.documentsError) {
            dom.documentList.append(
                documentState('刷新知识库失败', state.documentsError, {
                    label: '重试',
                    onClick: retryDocuments,
                    className: 'button button-quiet'
                }, true)
            );
        }
        state.documents.forEach((document, index) => {
            dom.documentList.append(createDocumentCard(document, index));
        });
    }

    function documentState(title, message, action, isError) {
        const wrapper = el('div', `doc-state${isError ? ' is-error' : ''}`);
        wrapper.append(el('strong', '', title));
        if (message) {
            wrapper.append(el('p', '', message));
        }
        if (action) {
            const button = el('button', action.className, action.label);
            button.type = 'button';
            button.addEventListener('click', action.onClick);
            wrapper.append(button);
        }
        return wrapper;
    }

    function createDocumentCard(document, index) {
        const deleting = state.deletingIds.has(document.id);
        const card = el('article', `doc-card${deleting ? ' is-deleting' : ''}`);

        const indexEl = el('div', 'doc-index', String(index + 1).padStart(2, '0'));

        const main = el('div', 'doc-main');
        const titleRow = el('div', 'doc-title-row');
        titleRow.append(el('h3', 'doc-name', document.name));
        const isDemo = document.source === 'DEMO';
        titleRow.append(el('span', `doc-source${isDemo ? '' : ' is-upload'}`, isDemo ? '示例' : '上传'));
        main.append(titleRow);

        const meta = el('div', 'doc-meta');
        meta.append(el('span', '', `${document.chunkCount} 个分块`));
        meta.append(el('span', '', document.pageCount != null ? `共 ${document.pageCount} 页` : '未分页'));
        meta.append(el('span', '', formatFileSize(document.fileSize)));
        meta.append(el('span', '', formatDate(document.createdAt)));
        main.append(meta);

        const deleteButton = el('button', 'doc-delete', deleting ? '删除中…' : '删除');
        deleteButton.type = 'button';
        deleteButton.disabled = deleting || state.documentsBusy;
        deleteButton.setAttribute('aria-label', `删除文档：${document.name}`);
        deleteButton.addEventListener('click', () => deleteDocument(document));

        card.append(indexEl, main, deleteButton);
        return card;
    }

    function openFilePicker() {
        if (state.documentsBusy) {
            return;
        }
        dom.fileInput.click();
    }

    async function handleFileInputChange() {
        const files = dom.fileInput.files;
        const file = files && files.length > 0 ? files[0] : null;
        dom.fileInput.value = '';
        if (file) {
            await uploadFile(file);
        }
    }

    async function uploadFile(file) {
        if (state.documentsBusy) {
            return;
        }
        const lowerName = (file.name || '').toLowerCase();
        const extension = lowerName.includes('.') ? lowerName.split('.').pop() : '';
        if (!ALLOWED_EXTENSIONS.includes(extension)) {
            setInlineStatus('仅支持 .txt、.md、.pdf 文件。', 'error');
            showToast('仅支持 .txt、.md、.pdf 文件', 'error');
            return;
        }
        if (file.size === 0) {
            setInlineStatus('文件内容为空，请重新选择。', 'error');
            return;
        }
        if (file.size > MAX_FILE_BYTES) {
            setInlineStatus('单个文件不能超过 10MB。', 'error');
            showToast('单个文件不能超过 10MB', 'error');
            return;
        }

        state.documentsBusy = true;
        updateDocumentControls();
        setInlineStatus(`正在上传并解析「${file.name}」…`, 'info');
        try {
            const formData = new FormData();
            formData.append('file', file, file.name);
            const created = await apiFetch(`${API}/documents`, {
                method: 'POST',
                body: formData
            });
            setInlineStatus(`已导入「${created.name}」：${created.chunkCount} 个分块。`, 'success');
            showToast(`已导入「${created.name}」`, 'success');
            await refreshDocumentsAfterChange();
        } catch (error) {
            const message = readableError(error);
            setInlineStatus(message, 'error');
            showToast(message, 'error');
        } finally {
            state.documentsBusy = false;
            updateDocumentControls();
            renderDocuments();
        }
    }

    async function importDemoDocuments() {
        if (state.documentsBusy) {
            return;
        }
        state.documentsBusy = true;
        updateDocumentControls();
        setInlineStatus('正在导入内置示例文档…', 'info');
        try {
            const result = await apiFetch(`${API}/documents/demo`, { method: 'POST' });
            const imported = result && Number.isFinite(result.importedCount) ? result.importedCount : 0;
            const skipped = result && Number.isFinite(result.skippedCount) ? result.skippedCount : 0;
            if (imported > 0) {
                setInlineStatus(`已导入 ${imported} 篇示例文档。`, 'success');
                showToast(`已导入 ${imported} 篇示例文档`, 'success');
            } else {
                setInlineStatus('内置示例文档已存在，无需重复导入。', 'info');
            }
            if (skipped > 0 && imported > 0) {
                setInlineStatus(`已导入 ${imported} 篇示例文档，另有 ${skipped} 篇已存在。`, 'success');
            }
            await refreshDocumentsAfterChange();
        } catch (error) {
            const message = readableError(error);
            setInlineStatus(message, 'error');
            showToast(message, 'error');
        } finally {
            state.documentsBusy = false;
            updateDocumentControls();
            renderDocuments();
        }
    }

    async function refreshDocumentsAfterChange() {
        try {
            await fetchDocuments();
            renderDocuments();
        } catch (error) {
            state.documentsError = readableError(error);
            renderDocuments();
        }
    }

    async function deleteDocument(document) {
        if (state.documentsBusy || state.deletingIds.has(document.id)) {
            return;
        }
        const confirmed = window.confirm(
            `确定删除「${document.name}」吗？该文档的所有分块与可检索内容将一并删除。`
        );
        if (!confirmed) {
            return;
        }
        state.deletingIds.add(document.id);
        renderDocuments();
        try {
            await apiFetch(`${API}/documents/${document.id}`, { method: 'DELETE' });
            showToast(`已删除「${document.name}」`, 'success');
            await refreshDocumentsAfterChange();
        } catch (error) {
            showToast(`删除失败：${readableError(error)}`, 'error');
        } finally {
            state.deletingIds.delete(document.id);
            renderDocuments();
        }
    }

    function updateDocumentControls() {
        dom.uploadButton.disabled = state.documentsBusy;
        dom.demoButton.disabled = state.documentsBusy;
        dom.dropZone.classList.toggle('is-busy', state.documentsBusy);
        dom.dropZone.setAttribute('aria-disabled', String(state.documentsBusy));
    }

    function setInlineStatus(message, type = 'info') {
        dom.uploadStatus.textContent = message || '';
        dom.uploadStatus.className = message ? `inline-status is-${type}` : 'inline-status';
    }

    /* -------------------------------------------------------
       Conversations
       ------------------------------------------------------- */

    async function initializeConversations() {
        state.loadingHistory = true;
        updateComposerState();
        try {
            const conversations = await apiFetch(`${API}/conversations`);
            state.conversations = Array.isArray(conversations) ? conversations : [];
            state.conversationsError = null;
            renderConversationSelect();
            if (state.conversations.length > 0) {
                await openConversation(state.conversations[0].id);
            } else {
                state.currentConversationId = null;
                state.messages = [];
                state.loadingHistory = false;
                renderMessages();
                updateComposerState();
            }
        } catch (error) {
            state.conversations = [];
            state.conversationsError = readableError(error);
            state.currentConversationId = null;
            state.messages = [];
            state.loadingHistory = false;
            renderConversationSelect();
            renderMessages();
            showChatError(`会话列表加载失败：${state.conversationsError}`);
            updateComposerState();
        }
    }

    function renderConversationSelect() {
        dom.conversationSelect.replaceChildren();
        if (state.conversationsError) {
            const option = el('option', '', '会话列表不可用');
            option.value = '';
            dom.conversationSelect.append(option);
            updateComposerState();
            return;
        }
        if (state.conversations.length === 0) {
            const option = el('option', '', '尚无会话');
            option.value = '';
            dom.conversationSelect.append(option);
            updateComposerState();
            return;
        }
        for (const conversation of state.conversations) {
            const option = el('option', '', `${conversation.title} · ${conversation.messageCount}`);
            option.value = String(conversation.id);
            dom.conversationSelect.append(option);
        }
        if (state.currentConversationId != null) {
            dom.conversationSelect.value = String(state.currentConversationId);
        }
        updateComposerState();
    }

    async function refreshConversationsQuietly() {
        try {
            const conversations = await apiFetch(`${API}/conversations`);
            state.conversations = Array.isArray(conversations) ? conversations : [];
            state.conversationsError = null;
            const stillExists = state.currentConversationId != null
                && state.conversations.some(conversation => conversation.id === state.currentConversationId);
            if (!stillExists) {
                state.currentConversationId = state.conversations.length > 0
                    ? state.conversations[0].id
                    : null;
            }
            renderConversationSelect();
        } catch (error) {
            // 会话列表刷新失败不打断当前回答；下一次操作会再次尝试。
        }
    }

    async function handleConversationChange() {
        if (state.sending || state.creatingConversation || state.loadingHistory) {
            renderConversationSelect();
            return;
        }
        const value = Number(dom.conversationSelect.value);
        if (!Number.isFinite(value) || value <= 0) {
            return;
        }
        await openConversation(value);
    }

    async function openConversation(conversationId) {
        state.currentConversationId = conversationId;
        state.loadingHistory = true;
        hideChatError();
        renderConversationSelect();
        updateComposerState();
        dom.messageList.replaceChildren(createThinkingMessage('正在加载会话历史'));
        showWelcome(false);
        dom.exampleStrip.hidden = true;
        scrollToBottom(false);

        try {
            const messages = await apiFetch(`${API}/conversations/${conversationId}/messages`);
            if (state.currentConversationId !== conversationId) {
                return;
            }
            state.messages = Array.isArray(messages) ? messages : [];
            renderMessages();
            scrollToBottom(false);
            dom.questionInput.focus({ preventScroll: true });
        } catch (error) {
            if (state.currentConversationId !== conversationId) {
                return;
            }
            state.messages = [];
            renderMessages();
            showChatError(`加载会话历史失败：${readableError(error)}`);
        } finally {
            if (state.currentConversationId === conversationId) {
                state.loadingHistory = false;
                updateComposerState();
            }
        }
    }

    async function createConversation() {
        if (state.sending || state.creatingConversation || state.loadingHistory) {
            return;
        }
        state.creatingConversation = true;
        hideChatError();
        updateComposerState();
        try {
            const created = await apiFetch(`${API}/conversations`, {
                method: 'POST',
                headers: { 'Content-Type': 'application/json' },
                body: JSON.stringify({})
            });
            state.currentConversationId = created.id;
            state.conversationsError = null;
            state.conversations = [created, ...state.conversations.filter(item => item.id !== created.id)];
            state.messages = [];
            renderConversationSelect();
            renderMessages();
            dom.questionInput.focus();
        } catch (error) {
            showChatError(`新建会话失败：${readableError(error)}`);
        } finally {
            state.creatingConversation = false;
            updateComposerState();
        }
    }

    function renderMessages() {
        dom.messageList.replaceChildren();
        for (const message of state.messages) {
            if (message.role === 'USER') {
                dom.messageList.append(createUserMessage(message.content, false));
            } else {
                dom.messageList.append(createAssistantMessage(message, false));
            }
        }
        const isEmpty = state.messages.length === 0;
        showWelcome(isEmpty);
        dom.exampleStrip.hidden = isEmpty;
    }

    function showWelcome(show) {
        dom.welcome.hidden = !show;
        dom.exampleStrip.hidden = show || state.messages.length === 0;
    }

    /* -------------------------------------------------------
       Examples
       ------------------------------------------------------- */

    function buildExamples() {
        dom.welcomeExamples.replaceChildren();
        dom.exampleChips.replaceChildren();
        EXAMPLE_QUESTIONS.forEach((question, index) => {
            const card = el('button', 'example-card');
            card.type = 'button';
            card.dataset.example = question;
            card.append(
                el('span', 'example-no', String(index + 1).padStart(2, '0')),
                el('span', 'example-question', question)
            );
            card.addEventListener('click', () => askQuestion(question));
            dom.welcomeExamples.append(card);

            const chip = el('button', 'example-chip', question);
            chip.type = 'button';
            chip.dataset.example = question;
            chip.addEventListener('click', () => askQuestion(question));
            dom.exampleChips.append(chip);
        });
    }

    /* -------------------------------------------------------
       Asking
       ------------------------------------------------------- */

    async function askQuestion(rawQuestion) {
        if (state.sending || state.loadingHistory) {
            return;
        }
        const question = (rawQuestion == null ? '' : String(rawQuestion)).trim();
        if (!question) {
            return;
        }
        if (question.length > 1000) {
            showChatError('问题不能超过 1000 个字符。');
            return;
        }

        state.sending = true;
        hideChatError();
        const previousInput = dom.questionInput.value;
        dom.questionInput.value = '';
        updateCharCount();
        autoGrowInput();
        updateComposerState();

        let pendingUser = null;
        let loadingMessage = null;
        try {
            if (state.currentConversationId == null) {
                const created = await apiFetch(`${API}/conversations`, {
                    method: 'POST',
                    headers: { 'Content-Type': 'application/json' },
                    body: JSON.stringify({})
                });
                state.currentConversationId = created.id;
                state.conversationsError = null;
                state.conversations = [created, ...state.conversations.filter(item => item.id !== created.id)];
                state.messages = [];
                renderConversationSelect();
                renderMessages();
            }

            const conversationId = state.currentConversationId;
            showWelcome(false);
            pendingUser = createUserMessage(question, true);
            dom.messageList.append(pendingUser);
            loadingMessage = createThinkingMessage('正在检索知识库并组织答案');
            dom.messageList.append(loadingMessage);
            updateComposerState();
            scrollToBottom(true);

            const response = await apiFetch(`${API}/conversations/${conversationId}/messages`, {
                method: 'POST',
                headers: { 'Content-Type': 'application/json' },
                body: JSON.stringify({ question })
            });

            pendingUser.remove();
            pendingUser = null;
            loadingMessage.remove();
            loadingMessage = null;

            const assistantMessage = {
                id: response.messageId,
                role: 'ASSISTANT',
                content: response.answer,
                citations: Array.isArray(response.citations) ? response.citations : [],
                retrieved: Array.isArray(response.retrieved) ? response.retrieved : [],
                answerMode: response.answerMode,
                warning: response.warning
            };
            state.messages.push(
                { role: 'USER', content: question },
                assistantMessage
            );
            dom.messageList.append(createUserMessage(question, false));
            dom.messageList.append(createAssistantMessage(assistantMessage, false));
            showWelcome(false);
            dom.exampleStrip.hidden = false;

            await refreshConversationsQuietly();
            scrollToBottom(true);
        } catch (error) {
            if (pendingUser) {
                pendingUser.remove();
            }
            if (loadingMessage) {
                loadingMessage.remove();
            }
            showChatError(readableError(error));
            if (state.messages.length === 0) {
                showWelcome(true);
            } else {
                showWelcome(false);
            }
            if (!dom.questionInput.value.trim()) {
                dom.questionInput.value = previousInput && previousInput.trim() ? previousInput : question;
                updateCharCount();
                autoGrowInput();
            }
        } finally {
            state.sending = false;
            updateComposerState();
            dom.questionInput.focus({ preventScroll: true });
            scrollToBottom(true);
        }
    }

    function updateComposerState() {
        const busy = state.sending || state.creatingConversation || state.loadingHistory;
        dom.questionInput.disabled = busy;
        dom.sendButton.disabled = busy || dom.questionInput.value.trim().length === 0;
        dom.newConversationButton.disabled = busy;
        dom.conversationSelect.disabled = busy
            || state.conversations.length === 0
            || Boolean(state.conversationsError);
        document.querySelectorAll('[data-example]').forEach(button => {
            button.disabled = busy;
        });
    }

    function updateCharCount() {
        dom.charCount.textContent = `${Array.from(dom.questionInput.value).length} / 1000`;
    }

    function autoGrowInput() {
        dom.questionInput.style.height = 'auto';
        dom.questionInput.style.height = `${Math.min(dom.questionInput.scrollHeight, 160)}px`;
    }

    function handleQuestionKeydown(event) {
        if (event.key !== 'Enter' || event.shiftKey || event.isComposing) {
            return;
        }
        event.preventDefault();
        if (!state.sending && !state.loadingHistory && dom.questionInput.value.trim()) {
            dom.askForm.requestSubmit();
        }
    }

    /* -------------------------------------------------------
       Message rendering
       ------------------------------------------------------- */

    function createUserMessage(content, pending) {
        const article = el('article', 'message message-user');
        article.append(el('div', 'message-label', '你'));
        const bubble = el('div', `user-bubble${pending ? ' is-pending' : ''}`, content);
        article.append(bubble);
        return article;
    }

    function createAssistantMessage(message, pending) {
        const article = el('article', 'message message-assistant');
        const label = el('div', 'message-label');
        label.append(el('span', 'assistant-name', 'DocuMind'));
        if (!pending && message.answerMode) {
            const tag = el('span', 'mode-tag', ANSWER_MODE_LABELS[message.answerMode] || '回答');
            tag.dataset.mode = message.answerMode;
            label.append(tag);
        }
        article.append(label);

        const bubble = el('div', 'assistant-bubble');
        bubble.append(el('div', 'answer-text', typeof message.content === 'string' ? message.content : ''));

        if (message.warning) {
            bubble.append(el('div', 'warning-banner', message.warning));
        }

        const citations = Array.isArray(message.citations) ? message.citations : [];
        const retrieved = Array.isArray(message.retrieved) ? message.retrieved : [];
        const evidence = createEvidenceDetails(citations, retrieved);
        if (evidence) {
            bubble.append(evidence);
        }
        article.append(bubble);
        return article;
    }

    function createThinkingMessage(text) {
        const article = el('article', 'message message-assistant message-loading');
        const label = el('div', 'message-label');
        label.append(el('span', 'assistant-name', 'DocuMind'));
        article.append(label);

        const bubble = el('div', 'assistant-bubble');
        const thinking = el('div', 'thinking');
        thinking.append(el('span', '', text));
        const dots = el('span', 'thinking-dots');
        dots.setAttribute('aria-hidden', 'true');
        dots.append(el('span'), el('span'), el('span'));
        thinking.append(dots);
        bubble.append(thinking);
        article.append(bubble);
        return article;
    }

    function createEvidenceDetails(citations, retrieved) {
        if (citations.length === 0 && retrieved.length === 0) {
            return null;
        }
        const details = el('details', 'evidence');
        const summary = el('summary');
        summary.append(
            el('span', 'evidence-summary-label', '引用与证据'),
            el('span', 'evidence-summary-count', `引用 ${citations.length} · 检索 ${retrieved.length}`)
        );
        details.append(summary);

        const panel = el('div', 'evidence-panel');
        if (citations.length > 0) {
            panel.append(el('div', 'evidence-group-label', '回答引用的来源'));
            for (const citation of citations) {
                panel.append(createSourceCard(citation));
            }
        } else {
            panel.append(el('div', 'evidence-group-label', '回答引用'));
            panel.append(el('p', 'evidence-empty', '本次回答没有引用具体来源。'));
        }

        if (retrieved.length > 0) {
            const retrievalDetails = el('details', 'retrieval-details');
            retrievalDetails.append(el('summary', '', `检索过程与全部候选（${retrieved.length}）`));
            const list = el('div', 'retrieval-list');
            for (const item of retrieved) {
                list.append(createRetrievalRow(item));
            }
            retrievalDetails.append(list);
            panel.append(retrievalDetails);
        }

        details.append(panel);
        return details;
    }

    function createSourceCard(item) {
        const card = el('article', 'source-card');
        const head = el('div', 'source-head');
        head.append(
            el('span', 'source-cite', `[${item.citationNo}]`),
            el('span', 'source-name', item.documentName || '未命名文档'),
            el('span', 'source-page', item.page != null ? `第 ${item.page} 页` : '未分页'),
            el('span', 'source-score', `RRF ${formatScore(item.score)}`)
        );
        card.append(head);
        card.append(el('div', 'source-snippet', formatSnippetForDisplay(item.snippet)));
        return card;
    }

    function createRetrievalRow(item) {
        const row = el('div', 'retrieval-row');
        const top = el('div', 'retrieval-top');
        top.append(
            el('span', 'retrieval-no', `[${item.citationNo}]`),
            el('span', 'retrieval-name', item.documentName || '未命名文档'),
            el('span', 'retrieval-page', item.page != null ? `第 ${item.page} 页` : '未分页')
        );
        const scoreParts = [];
        if (item.bm25Score != null) {
            scoreParts.push(`BM25 ${formatScore(item.bm25Score)}`);
        }
        if (item.vectorScore != null) {
            scoreParts.push(`向量 ${formatScore(item.vectorScore)}`);
        }
        scoreParts.push(`RRF ${formatScore(item.score)}`);
        top.append(el('span', 'retrieval-scores', scoreParts.join(' · ')));
        row.append(top);
        row.append(el('div', 'retrieval-snippet', formatSnippetForDisplay(item.snippet)));
        return row;
    }

    function showChatError(message) {
        dom.chatError.replaceChildren(
            el('strong', 'chat-error-title', '这次操作没有完成'),
            el('p', 'chat-error-message', message)
        );
        dom.chatError.hidden = false;
        scrollToBottom(true);
    }

    function hideChatError() {
        dom.chatError.hidden = true;
        dom.chatError.replaceChildren();
    }

    function scrollToBottom(smooth) {
        const reduceMotion = window.matchMedia('(prefers-reduced-motion: reduce)').matches;
        const top = dom.chatScroll.scrollHeight;
        window.requestAnimationFrame(() => {
            dom.chatScroll.scrollTo({
                top,
                behavior: smooth && !reduceMotion ? 'smooth' : 'auto'
            });
        });
    }

    /* -------------------------------------------------------
       Helpers
       ------------------------------------------------------- */

    function formatSnippetForDisplay(text) {
        if (typeof text !== 'string') {
            return '';
        }
        return text
            .replace(/\r\n?/g, '\n')
            .split('\n')
            .map(line => line
                .replace(/^\s{0,3}#{1,6}\s*/, '')
                .replace(/^\s{0,3}>\s?/, '')
                .replace(/^\s*(?:[-*+]|\d+[.)])\s+/, '')
                .replace(/\[([^\]]+)\]\([^)]*\)/g, '$1')
                .replace(/\*\*|__|`/g, ''))
            .join('\n')
            .trim();
    }

    function formatScore(value) {
        const number = Number(value);
        if (!Number.isFinite(number)) {
            return '—';
        }
        return number.toFixed(4);
    }

    function formatFileSize(bytes) {
        const size = Number(bytes);
        if (!Number.isFinite(size) || size < 0) {
            return '—';
        }
        if (size < 1024) {
            return `${size} B`;
        }
        if (size < 1024 * 1024) {
            return `${(size / 1024).toFixed(1)} KB`;
        }
        return `${(size / (1024 * 1024)).toFixed(2)} MB`;
    }

    function formatDate(value) {
        if (!value) {
            return '—';
        }
        const date = new Date(value);
        if (Number.isNaN(date.getTime())) {
            return '—';
        }
        return date.toLocaleDateString('zh-CN', {
            year: 'numeric',
            month: '2-digit',
            day: '2-digit'
        });
    }

    function showToast(message, type = 'info') {
        const toast = el('div', `toast is-${type}`, message);
        dom.toastRegion.append(toast);
        window.setTimeout(() => {
            toast.remove();
        }, 4200);
    }

    /* -------------------------------------------------------
       Event bindings
       ------------------------------------------------------- */

    function bindEvents() {
        dom.dropZone.addEventListener('click', openFilePicker);
        dom.dropZone.addEventListener('keydown', event => {
            if (event.key === 'Enter' || event.key === ' ') {
                event.preventDefault();
                openFilePicker();
            }
        });
        dom.fileInput.addEventListener('click', event => event.stopPropagation());
        dom.fileInput.addEventListener('change', handleFileInputChange);
        dom.uploadButton.addEventListener('click', openFilePicker);
        dom.demoButton.addEventListener('click', importDemoDocuments);

        dom.dropZone.addEventListener('dragenter', event => {
            event.preventDefault();
            dragDepth += 1;
            if (!state.documentsBusy) {
                dom.dropZone.classList.add('is-dragover');
            }
        });
        dom.dropZone.addEventListener('dragover', event => {
            event.preventDefault();
            if (event.dataTransfer) {
                event.dataTransfer.dropEffect = 'copy';
            }
        });
        dom.dropZone.addEventListener('dragleave', event => {
            event.preventDefault();
            dragDepth = Math.max(0, dragDepth - 1);
            if (dragDepth === 0) {
                dom.dropZone.classList.remove('is-dragover');
            }
        });
        dom.dropZone.addEventListener('drop', async event => {
            event.preventDefault();
            dragDepth = 0;
            dom.dropZone.classList.remove('is-dragover');
            if (state.documentsBusy) {
                return;
            }
            const files = event.dataTransfer ? event.dataTransfer.files : null;
            if (!files || files.length === 0) {
                return;
            }
            if (files.length > 1) {
                setInlineStatus('一次仅支持上传一个文件。', 'error');
                return;
            }
            await uploadFile(files[0]);
        });

        dom.askForm.addEventListener('submit', event => {
            event.preventDefault();
            if (state.sending || state.loadingHistory) {
                return;
            }
            const question = dom.questionInput.value.trim();
            if (!question) {
                return;
            }
            askQuestion(question);
        });
        dom.questionInput.addEventListener('input', () => {
            updateCharCount();
            autoGrowInput();
            updateComposerState();
        });
        dom.questionInput.addEventListener('keydown', handleQuestionKeydown);
        dom.conversationSelect.addEventListener('change', handleConversationChange);
        dom.newConversationButton.addEventListener('click', createConversation);
    }
})();
