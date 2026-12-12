import React, { useEffect, useRef, useState } from 'react';
import api, { extractErrorMessage, getStoredUser } from '../services/api';
import Navbar from '../components/Navbar';

const CHATBOT_STARTER_PROMPTS = [
    'Where is the coding competition conducted?',
    'What are the rules and guidelines for our event?',
    'What is a hackathon?',
    'How should I prepare for a hackathon?',
];

const AGENT_STARTER_PROMPTS = [
    'Show me all upcoming events and available seats',
    'What are my current event registrations?',
    'Recommend events if I am interested in coding',
    'What are the rules for the coding competition?',
];

function Assistant() {
    const user = getStoredUser();
    const fileInputRef = useRef(null);
    const messagesEndRef = useRef(null);

    const [mode, setMode] = useState('chatbot'); // 'chatbot' | 'agent'

    // Existing RAG Chatbot state
    const [chatMessages, setChatMessages] = useState([
        {
            role: 'assistant',
            content:
                'Hello! I am your AI Event Assistant. Ask me about uploaded event schedules, venues, rules, and registration guidelines, or ask general questions like how to prepare for a hackathon.',
            foundInDocuments: false,
            sources: [],
        },
    ]);
    const [chatQuestion, setChatQuestion] = useState('');
    const [askingChatbot, setAskingChatbot] = useState(false);
    const [chatError, setChatError] = useState('');

    // AI Event Agent (Tool-Calling) state
    const [agentMessages, setAgentMessages] = useState([
        {
            role: 'assistant',
            content:
                'Hello! I am the AI Event Agent. I can discover and compare live events, check your registrations, search uploaded event documents, recommend events, and assist with registrations or cancellations (with your confirmation).',
            toolsUsed: [],
            foundInDocuments: false,
            sources: [],
            pendingAction: null,
            actionResolved: false,
        },
    ]);
    const [agentPrompt, setAgentPrompt] = useState('');
    const [askingAgent, setAskingAgent] = useState(false);
    const [confirmingActionId, setConfirmingActionId] = useState(null);
    const [agentError, setAgentError] = useState('');

    // Knowledge Base PDF Upload state
    const [documents, setDocuments] = useState([]);
    const [loadingDocs, setLoadingDocs] = useState(true);
    const [selectedFile, setSelectedFile] = useState(null);
    const [uploading, setUploading] = useState(false);
    const [docFeedback, setDocFeedback] = useState({ type: '', text: '' });

    const fetchDocuments = async () => {
        setLoadingDocs(true);
        try {
            const res = await api.get('/chat/documents');
            setDocuments(res.data?.documents || []);
        } catch (err) {
            setDocFeedback({
                type: 'error',
                text: extractErrorMessage(err, 'Unable to load uploaded event documents.'),
            });
        } finally {
            setLoadingDocs(false);
        }
    };

    useEffect(() => {
        fetchDocuments();
    }, []);

    useEffect(() => {
        messagesEndRef.current?.scrollIntoView({ behavior: 'smooth' });
    }, [chatMessages, agentMessages, askingChatbot, askingAgent, mode]);

    const sendChatbotQuestion = async (promptText) => {
        const trimmed = (promptText ?? chatQuestion).trim();
        if (!trimmed || askingChatbot) return;

        setChatError('');
        const userMessage = { role: 'user', content: trimmed };
        const historyPayload = chatMessages.slice(-6).map((m) => ({
            role: m.role,
            content: m.content,
        }));

        setChatMessages((prev) => [...prev, userMessage]);
        setChatQuestion('');
        setAskingChatbot(true);

        try {
            const res = await api.post('/chat/ask', {
                question: trimmed,
                history: historyPayload,
            });

            const data = res.data || {};
            setChatMessages((prev) => [
                ...prev,
                {
                    role: 'assistant',
                    content: data.answer || 'No response received.',
                    foundInDocuments: Boolean(data.foundInDocuments),
                    sources: Array.isArray(data.sources) ? data.sources : [],
                },
            ]);
        } catch (err) {
            setChatError(
                extractErrorMessage(
                    err,
                    'Unable to get an answer from the AI Event Assistant.'
                )
            );
        } finally {
            setAskingChatbot(false);
        }
    };

    const getLatestUnresolvedPendingId = () => {
        for (let i = agentMessages.length - 1; i >= 0; i -= 1) {
            const msg = agentMessages[i];
            if (msg.pendingAction && !msg.actionResolved) {
                return msg.pendingAction.actionId;
            }
        }
        return null;
    };

    const markPendingActionResolved = (actionId) => {
        setAgentMessages((prev) =>
            prev.map((m) =>
                m.pendingAction?.actionId === actionId ? { ...m, actionResolved: true } : m
            )
        );
    };

    const sendAgentMessage = async (promptText) => {
        const trimmed = (promptText ?? agentPrompt).trim();
        if (!trimmed || askingAgent) return;

        setAgentError('');
        const activePendingId = getLatestUnresolvedPendingId();
        const userMessage = { role: 'user', content: trimmed };
        const historyPayload = agentMessages.slice(-8).map((m) => ({
            role: m.role,
            content: m.content,
        }));

        setAgentMessages((prev) => [...prev, userMessage]);
        setAgentPrompt('');
        setAskingAgent(true);

        try {
            const res = await api.post(
                '/agent/chat',
                {
                    message: trimmed,
                    userId: user?.id,
                    history: historyPayload,
                    pendingActionId: activePendingId,
                },
                {
                    headers: {
                        'X-User-Id': user?.id,
                    },
                }
            );

            const data = res.data || {};
            if (activePendingId && data.executed !== undefined) {
                markPendingActionResolved(activePendingId);
            }

            setAgentMessages((prev) => [
                ...prev,
                {
                    role: 'assistant',
                    content: data.answer || 'No response received.',
                    toolsUsed: Array.isArray(data.toolsUsed) ? data.toolsUsed : [],
                    foundInDocuments: Boolean(data.foundInDocuments),
                    sources: Array.isArray(data.sources) ? data.sources : [],
                    pendingAction: data.pendingAction || null,
                    actionResolved: false,
                },
            ]);
        } catch (err) {
            setAgentError(
                extractErrorMessage(
                    err,
                    'Unable to get a response from the AI Event Agent.'
                )
            );
        } finally {
            setAskingAgent(false);
        }
    };

    const handleAgentConfirmation = async (actionId, decision) => {
        if (!actionId || confirmingActionId) return;

        setAgentError('');
        setConfirmingActionId(actionId);
        try {
            const res = await api.post(
                '/agent/confirm',
                {
                    actionId,
                    decision,
                    userId: user?.id,
                },
                {
                    headers: {
                        'X-User-Id': user?.id,
                    },
                }
            );

            markPendingActionResolved(actionId);
            const data = res.data || {};
            setAgentMessages((prev) => [
                ...prev,
                {
                    role: 'assistant',
                    content: data.answer || 'Action processed.',
                    toolsUsed: Array.isArray(data.toolsUsed) ? data.toolsUsed : [],
                    foundInDocuments: Boolean(data.foundInDocuments),
                    sources: Array.isArray(data.sources) ? data.sources : [],
                    pendingAction: null,
                    actionResolved: true,
                },
            ]);
        } catch (err) {
            setAgentError(
                extractErrorMessage(err, 'Unable to process action confirmation.')
            );
        } finally {
            setConfirmingActionId(null);
        }
    };

    const handleFormSubmit = (e) => {
        e.preventDefault();
        if (mode === 'agent') {
            sendAgentMessage(agentPrompt);
        } else {
            sendChatbotQuestion(chatQuestion);
        }
    };

    const handleUpload = async (e) => {
        e.preventDefault();
        setDocFeedback({ type: '', text: '' });

        if (!selectedFile) {
            setDocFeedback({ type: 'error', text: 'Please select a PDF file to upload.' });
            return;
        }
        if (!selectedFile.name.toLowerCase().endsWith('.pdf')) {
            setDocFeedback({ type: 'error', text: 'Only PDF (.pdf) files are allowed.' });
            return;
        }

        const formData = new FormData();
        formData.append('file', selectedFile);

        setUploading(true);
        try {
            const res = await api.post('/chat/documents', formData, {
                headers: {
                    'Content-Type': 'multipart/form-data',
                    'X-User-Id': user?.id,
                },
            });

            const info = res.data || {};
            setDocFeedback({
                type: 'success',
                text: `${info.message || 'Document uploaded.'} (${info.pagesProcessed ?? 0} pages, ${info.chunksStored ?? 0} chunks indexed)`,
            });
            setSelectedFile(null);
            if (fileInputRef.current) {
                fileInputRef.current.value = '';
            }
            await fetchDocuments();
        } catch (err) {
            setDocFeedback({
                type: 'error',
                text: extractErrorMessage(err, 'Failed to upload PDF document.'),
            });
        } finally {
            setUploading(false);
        }
    };

    const handleDeleteDocument = async (documentName) => {
        const confirmed = window.confirm(
            `Remove "${documentName}" from the AI Event Assistant knowledge base?`
        );
        if (!confirmed) return;

        setDocFeedback({ type: '', text: '' });
        try {
            await api.delete(`/chat/documents/${encodeURIComponent(documentName)}`, {
                headers: {
                    'X-User-Id': user?.id,
                },
            });
            setDocFeedback({
                type: 'success',
                text: `Removed "${documentName}".`,
            });
            await fetchDocuments();
        } catch (err) {
            setDocFeedback({
                type: 'error',
                text: extractErrorMessage(err, 'Unable to delete document.'),
            });
        }
    };

    const handleClearChat = () => {
        if (mode === 'agent') {
            setAgentError('');
            setAgentMessages([
                {
                    role: 'assistant',
                    content:
                        'Agent conversation cleared. Ask me to discover events, check your registrations, search guidelines, or recommend events.',
                    toolsUsed: [],
                    foundInDocuments: false,
                    sources: [],
                    pendingAction: null,
                    actionResolved: false,
                },
            ]);
            return;
        }

        setChatError('');
        setChatMessages([
            {
                role: 'assistant',
                content:
                    'Chat cleared. Ask any question about your uploaded event PDFs or general event preparation.',
                foundInDocuments: false,
                sources: [],
            },
        ]);
    };

    const isAgentMode = mode === 'agent';
    const activeMessages = isAgentMode ? agentMessages : chatMessages;
    const isBusy = isAgentMode ? askingAgent : askingChatbot;
    const activeError = isAgentMode ? agentError : chatError;
    const activeInput = isAgentMode ? agentPrompt : chatQuestion;
    const activeStarterPrompts = isAgentMode ? AGENT_STARTER_PROMPTS : CHATBOT_STARTER_PROMPTS;

    return (
        <div className="app-shell">
            <Navbar />

            <main className="page-container">
                <section className="page-header">
                    <div>
                        <h1>AI Event Assistant</h1>
                        <p className="page-subtitle">
                            Use the RAG Chatbot for document Q&amp;A or switch to the AI Event Agent for live event tools and registration assistance.
                        </p>
                    </div>
                    <button type="button" className="btn btn-secondary" onClick={handleClearChat}>
                        Clear Conversation
                    </button>
                </section>

                <div className="assistant-layout">
                    <section className="card chat-panel">
                        <div className="mode-tabs" role="tablist" aria-label="Assistant mode">
                            <button
                                type="button"
                                role="tab"
                                aria-selected={!isAgentMode}
                                className={`mode-tab ${!isAgentMode ? 'active' : ''}`}
                                onClick={() => setMode('chatbot')}
                            >
                                RAG Chatbot
                            </button>
                            <button
                                type="button"
                                role="tab"
                                aria-selected={isAgentMode}
                                className={`mode-tab ${isAgentMode ? 'active' : ''}`}
                                onClick={() => setMode('agent')}
                            >
                                AI Event Agent (Tools)
                            </button>
                        </div>

                        <div className="starter-prompts">
                            {activeStarterPrompts.map((prompt) => (
                                <button
                                    key={prompt}
                                    type="button"
                                    className="prompt-chip"
                                    onClick={() =>
                                        isAgentMode
                                            ? sendAgentMessage(prompt)
                                            : sendChatbotQuestion(prompt)
                                    }
                                    disabled={isBusy}
                                >
                                    {prompt}
                                </button>
                            ))}
                        </div>

                        <div className="chat-messages">
                            {activeMessages.map((msg, idx) => (
                                <div
                                    key={idx}
                                    className={`chat-bubble ${
                                        msg.role === 'user' ? 'chat-user' : 'chat-assistant'
                                    }`}
                                >
                                    <div className="chat-bubble-header">
                                        <strong>
                                            {msg.role === 'user'
                                                ? 'You'
                                                : isAgentMode
                                                ? 'AI Event Agent'
                                                : 'AI Event Assistant'}
                                        </strong>
                                        {msg.role === 'assistant' && idx > 0 && (
                                            <span
                                                className={`badge ${
                                                    msg.foundInDocuments ? 'badge-success' : 'badge-muted'
                                                }`}
                                            >
                                                {msg.foundInDocuments
                                                    ? 'From Event Documents'
                                                    : isAgentMode && msg.toolsUsed?.length > 0
                                                    ? 'Live Event Data'
                                                    : 'General AI Response'}
                                            </span>
                                        )}
                                    </div>

                                    <p className="chat-text">{msg.content}</p>

                                    {isAgentMode && msg.toolsUsed && msg.toolsUsed.length > 0 && (
                                        <div className="chat-sources">
                                            <span className="sources-label">Tools Used:</span>
                                            <div className="tool-pills">
                                                {msg.toolsUsed.map((toolName, tIdx) => (
                                                    <span key={tIdx} className="tool-pill">
                                                        {toolName}
                                                    </span>
                                                ))}
                                            </div>
                                        </div>
                                    )}

                                    {msg.foundInDocuments && msg.sources && msg.sources.length > 0 && (
                                        <div className="chat-sources">
                                            <span className="sources-label">Sources:</span>
                                            <div className="source-pills">
                                                {msg.sources.map((src, sIdx) => (
                                                    <span key={sIdx} className="source-pill">
                                                        {src.documentName}
                                                        {src.pages && src.pages.length > 0
                                                            ? ` (Page ${src.pages.join(', ')})`
                                                            : ''}
                                                    </span>
                                                ))}
                                            </div>
                                        </div>
                                    )}

                                    {isAgentMode && msg.pendingAction && !msg.actionResolved && (
                                        <div className="pending-action-box">
                                            <p className="pending-action-title">
                                                Confirmation Required
                                            </p>
                                            <p className="pending-action-summary">
                                                {msg.pendingAction.summary}
                                            </p>
                                            <div className="pending-action-buttons">
                                                <button
                                                    type="button"
                                                    className="btn btn-primary btn-sm"
                                                    disabled={confirmingActionId === msg.pendingAction.actionId}
                                                    onClick={() =>
                                                        handleAgentConfirmation(
                                                            msg.pendingAction.actionId,
                                                            'confirm'
                                                        )
                                                    }
                                                >
                                                    {confirmingActionId === msg.pendingAction.actionId
                                                        ? 'Confirming...'
                                                        : 'Confirm Action'}
                                                </button>
                                                <button
                                                    type="button"
                                                    className="btn btn-secondary btn-sm"
                                                    disabled={confirmingActionId === msg.pendingAction.actionId}
                                                    onClick={() =>
                                                        handleAgentConfirmation(
                                                            msg.pendingAction.actionId,
                                                            'cancel'
                                                        )
                                                    }
                                                >
                                                    Cancel
                                                </button>
                                            </div>
                                        </div>
                                    )}
                                </div>
                            ))}

                            {isBusy && (
                                <div className="chat-bubble chat-assistant">
                                    <div className="chat-bubble-header">
                                        <strong>{isAgentMode ? 'AI Event Agent' : 'AI Event Assistant'}</strong>
                                    </div>
                                    <p className="chat-text muted-note">
                                        {isAgentMode
                                            ? 'Selecting tools and processing your request...'
                                            : 'Searching event documents and generating response...'}
                                    </p>
                                </div>
                            )}

                            <div ref={messagesEndRef} />
                        </div>

                        {activeError && <div className="alert alert-error">{activeError}</div>}

                        <form onSubmit={handleFormSubmit} className="chat-input-form">
                            <input
                                type="text"
                                placeholder={
                                    isAgentMode
                                        ? 'Ask the Agent to find events, check your registrations, search guidelines, or register...'
                                        : 'Ask about venues, schedules, rules, registration, or general event tips...'
                                }
                                value={activeInput}
                                onChange={(e) =>
                                    isAgentMode
                                        ? setAgentPrompt(e.target.value)
                                        : setChatQuestion(e.target.value)
                                }
                                disabled={isBusy}
                                required
                            />
                            <button
                                type="submit"
                                className="btn btn-primary"
                                disabled={isBusy || !activeInput.trim()}
                            >
                                {isBusy ? 'Sending...' : 'Ask'}
                            </button>
                        </form>
                    </section>

                    <aside className="card docs-panel">
                        <h2>Event Knowledge Base</h2>
                        <p className="docs-subtitle">
                            Authorized users can upload event brochures, schedules, venue maps, rules, or FAQs as PDFs.
                        </p>

                        {docFeedback.text && (
                            <div
                                className={`alert ${
                                    docFeedback.type === 'success' ? 'alert-success' : 'alert-error'
                                }`}
                            >
                                {docFeedback.text}
                            </div>
                        )}

                        <form onSubmit={handleUpload} className="form-stack upload-form">
                            <div className="form-group">
                                <label htmlFor="event-pdf-upload">Upload Event PDF</label>
                                <input
                                    ref={fileInputRef}
                                    id="event-pdf-upload"
                                    type="file"
                                    accept=".pdf,application/pdf"
                                    onChange={(e) => setSelectedFile(e.target.files?.[0] || null)}
                                />
                            </div>
                            <button
                                type="submit"
                                className="btn btn-primary btn-block"
                                disabled={uploading || !selectedFile}
                            >
                                {uploading ? 'Uploading & Indexing...' : 'Upload PDF Document'}
                            </button>
                        </form>

                        <div className="docs-list-section">
                            <div className="docs-list-header">
                                <h3>Uploaded Documents</h3>
                                <button
                                    type="button"
                                    className="btn btn-secondary btn-sm"
                                    onClick={fetchDocuments}
                                    disabled={loadingDocs}
                                >
                                    Refresh
                                </button>
                            </div>

                            {loadingDocs ? (
                                <p className="muted-note">Loading documents...</p>
                            ) : documents.length === 0 ? (
                                <p className="muted-note">
                                    No PDF documents uploaded yet. General AI questions still work!
                                </p>
                            ) : (
                                <ul className="doc-list">
                                    {documents.map((doc) => (
                                        <li key={doc.documentName} className="doc-item">
                                            <div className="doc-info">
                                                <strong className="doc-name">{doc.documentName}</strong>
                                                <span className="doc-meta">
                                                    {doc.pagesIndexed} pages &middot; {doc.chunksIndexed} chunks
                                                </span>
                                            </div>
                                            <button
                                                type="button"
                                                className="btn btn-danger btn-sm"
                                                onClick={() => handleDeleteDocument(doc.documentName)}
                                            >
                                                Remove
                                            </button>
                                        </li>
                                    ))}
                                </ul>
                            )}
                        </div>
                    </aside>
                </div>
            </main>
        </div>
    );
}

export default Assistant;
