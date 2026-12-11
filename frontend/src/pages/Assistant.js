import React, { useEffect, useRef, useState } from 'react';
import api, { extractErrorMessage, getStoredUser } from '../services/api';
import Navbar from '../components/Navbar';

const STARTER_PROMPTS = [
    'Where is the coding competition conducted?',
    'What are the rules and guidelines for our event?',
    'What is a hackathon?',
    'How should I prepare for a hackathon?',
];

function Assistant() {
    const user = getStoredUser();
    const fileInputRef = useRef(null);
    const messagesEndRef = useRef(null);

    const [messages, setMessages] = useState([
        {
            role: 'assistant',
            content:
                'Hello! I am your AI Event Assistant. Ask me about uploaded event schedules, venues, rules, and registration guidelines, or ask general questions like how to prepare for a hackathon.',
            foundInDocuments: false,
            sources: [],
        },
    ]);
    const [question, setQuestion] = useState('');
    const [asking, setAsking] = useState(false);
    const [chatError, setChatError] = useState('');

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
    }, [messages, asking]);

    const sendQuestion = async (promptText) => {
        const trimmed = (promptText ?? question).trim();
        if (!trimmed || asking) return;

        setChatError('');
        const userMessage = { role: 'user', content: trimmed };
        const historyPayload = messages.slice(-6).map((m) => ({
            role: m.role,
            content: m.content,
        }));

        setMessages((prev) => [...prev, userMessage]);
        setQuestion('');
        setAsking(true);

        try {
            const res = await api.post('/chat/ask', {
                question: trimmed,
                history: historyPayload,
            });

            const data = res.data || {};
            setMessages((prev) => [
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
            setAsking(false);
        }
    };

    const handleFormSubmit = (e) => {
        e.preventDefault();
        sendQuestion(question);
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
        setChatError('');
        setMessages([
            {
                role: 'assistant',
                content:
                    'Chat cleared. Ask any question about your uploaded event PDFs or general event preparation.',
                foundInDocuments: false,
                sources: [],
            },
        ]);
    };

    return (
        <div className="app-shell">
            <Navbar />

            <main className="page-container">
                <section className="page-header">
                    <div>
                        <h1>AI Event Assistant</h1>
                        <p className="page-subtitle">
                            Ask questions about event schedules, venues, rules, and FAQs, or upload event PDF brochures.
                        </p>
                    </div>
                    <button type="button" className="btn btn-secondary" onClick={handleClearChat}>
                        Clear Conversation
                    </button>
                </section>

                <div className="assistant-layout">
                    <section className="card chat-panel">
                        <div className="starter-prompts">
                            {STARTER_PROMPTS.map((prompt) => (
                                <button
                                    key={prompt}
                                    type="button"
                                    className="prompt-chip"
                                    onClick={() => sendQuestion(prompt)}
                                    disabled={asking}
                                >
                                    {prompt}
                                </button>
                            ))}
                        </div>

                        <div className="chat-messages">
                            {messages.map((msg, idx) => (
                                <div
                                    key={idx}
                                    className={`chat-bubble ${
                                        msg.role === 'user' ? 'chat-user' : 'chat-assistant'
                                    }`}
                                >
                                    <div className="chat-bubble-header">
                                        <strong>{msg.role === 'user' ? 'You' : 'AI Event Assistant'}</strong>
                                        {msg.role === 'assistant' && idx > 0 && (
                                            <span
                                                className={`badge ${
                                                    msg.foundInDocuments ? 'badge-success' : 'badge-muted'
                                                }`}
                                            >
                                                {msg.foundInDocuments
                                                    ? 'From Event Documents'
                                                    : 'General AI Response'}
                                            </span>
                                        )}
                                    </div>

                                    <p className="chat-text">{msg.content}</p>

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
                                </div>
                            ))}

                            {asking && (
                                <div className="chat-bubble chat-assistant">
                                    <div className="chat-bubble-header">
                                        <strong>AI Event Assistant</strong>
                                    </div>
                                    <p className="chat-text muted-note">
                                        Searching event documents and generating response...
                                    </p>
                                </div>
                            )}

                            <div ref={messagesEndRef} />
                        </div>

                        {chatError && <div className="alert alert-error">{chatError}</div>}

                        <form onSubmit={handleFormSubmit} className="chat-input-form">
                            <input
                                type="text"
                                placeholder="Ask about venues, schedules, rules, registration, or general event tips..."
                                value={question}
                                onChange={(e) => setQuestion(e.target.value)}
                                disabled={asking}
                                required
                            />
                            <button
                                type="submit"
                                className="btn btn-primary"
                                disabled={asking || !question.trim()}
                            >
                                {asking ? 'Sending...' : 'Ask'}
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
