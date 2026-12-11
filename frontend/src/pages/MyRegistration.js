import React, { useCallback, useEffect, useState } from 'react';
import { Link } from 'react-router-dom';
import api, { extractErrorMessage, getStoredUser } from '../services/api';
import Navbar from '../components/Navbar';

function MyRegistration() {
    const [registrations, setRegistrations] = useState([]);
    const [loading, setLoading] = useState(true);
    const [cancellingId, setCancellingId] = useState(null);
    const [feedback, setFeedback] = useState({ type: '', text: '' });

    const user = getStoredUser();

    const fetchMyRegistrations = useCallback(async () => {
        if (!user?.id) return;
        setLoading(true);
        try {
            const res = await api.get(`/registrations/user/${user.id}`);
            setRegistrations(res.data || []);
        } catch (err) {
            setFeedback({
                type: 'error',
                text: extractErrorMessage(err, 'Unable to load your registrations.'),
            });
        } finally {
            setLoading(false);
        }
    }, [user?.id]);

    useEffect(() => {
        fetchMyRegistrations();
    }, [fetchMyRegistrations]);

    const handleCancel = async (registration) => {
        const confirmed = window.confirm(
            `Cancel your registration for "${registration.eventName}"?`
        );
        if (!confirmed) return;

        setCancellingId(registration.id);
        setFeedback({ type: '', text: '' });

        try {
            await api.put(`/registrations/${registration.id}/cancel`);
            setFeedback({
                type: 'success',
                text: `Registration for "${registration.eventName}" has been cancelled.`,
            });
            await fetchMyRegistrations();
        } catch (err) {
            setFeedback({
                type: 'error',
                text: extractErrorMessage(err, 'Unable to cancel registration.'),
            });
        } finally {
            setCancellingId(null);
        }
    };

    const activeCount = registrations.filter((r) => r.status === 'ACTIVE').length;

    return (
        <div className="app-shell">
            <Navbar />

            <main className="page-container">
                <section className="page-header">
                    <div>
                        <h1>My Registrations</h1>
                        <p className="page-subtitle">
                            Track your active and cancelled event registrations ({activeCount} active).
                        </p>
                    </div>
                    <Link to="/dashboard" className="btn btn-primary">
                        Browse Events
                    </Link>
                </section>

                {feedback.text && (
                    <div className={`alert ${feedback.type === 'success' ? 'alert-success' : 'alert-error'}`}>
                        {feedback.text}
                    </div>
                )}

                {loading ? (
                    <div className="card empty-state">
                        <p>Loading your registrations...</p>
                    </div>
                ) : registrations.length === 0 ? (
                    <div className="card empty-state">
                        <h3>No registrations yet</h3>
                        <p>Visit the Events page to register for an upcoming event.</p>
                        <Link to="/dashboard" className="btn btn-primary">
                            Explore Events
                        </Link>
                    </div>
                ) : (
                    <div className="event-grid">
                        {registrations.map((reg) => {
                            const isActive = reg.status === 'ACTIVE';
                            return (
                                <article key={reg.id} className="card event-card">
                                    <div className="event-card-header">
                                        <h3 className="event-title">{reg.eventName}</h3>
                                        <span className={`badge ${isActive ? 'badge-success' : 'badge-muted'}`}>
                                            {reg.status}
                                        </span>
                                    </div>

                                    {reg.description && (
                                        <p className="event-description">{reg.description}</p>
                                    )}

                                    <div className="event-meta">
                                        <div className="meta-item">
                                            <span className="meta-label">Event Date</span>
                                            <span className="meta-value">{reg.eventDate || 'TBD'}</span>
                                        </div>
                                        <div className="meta-item">
                                            <span className="meta-label">Registration ID</span>
                                            <span className="meta-value">#{reg.id}</span>
                                        </div>
                                    </div>

                                    <div className="event-card-actions">
                                        {isActive ? (
                                            <button
                                                type="button"
                                                className="btn btn-danger"
                                                onClick={() => handleCancel(reg)}
                                                disabled={cancellingId === reg.id}
                                            >
                                                {cancellingId === reg.id
                                                    ? 'Cancelling...'
                                                    : 'Cancel Registration'}
                                            </button>
                                        ) : (
                                            <span className="muted-note">Registration cancelled</span>
                                        )}

                                        {reg.eventId && (
                                            <Link
                                                to={`/events/${reg.eventId}/participants`}
                                                className="btn btn-secondary"
                                            >
                                                Participants
                                            </Link>
                                        )}
                                    </div>
                                </article>
                            );
                        })}
                    </div>
                )}
            </main>
        </div>
    );
}

export default MyRegistration;
