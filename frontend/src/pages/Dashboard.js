import React, { useCallback, useEffect, useMemo, useState } from 'react';
import { Link } from 'react-router-dom';
import api, { extractErrorMessage, getStoredUser } from '../services/api';
import EventCard from '../components/EventCard';
import Navbar from '../components/Navbar';

function Dashboard() {
    const [events, setEvents] = useState([]);
    const [activeEventIds, setActiveEventIds] = useState(new Set());
    const [loading, setLoading] = useState(true);
    const [registeringId, setRegisteringId] = useState(null);
    const [searchQuery, setSearchQuery] = useState('');
    const [feedback, setFeedback] = useState({ type: '', text: '' });

    const user = getStoredUser();

    const loadDashboardData = useCallback(async () => {
        setLoading(true);
        try {
            const [eventsRes, regsRes] = await Promise.all([
                api.get('/events'),
                user?.id ? api.get('/registrations/my-registrations') : Promise.resolve({ data: [] }),
            ]);

            setEvents(eventsRes.data || []);

            const activeIds = new Set(
                (regsRes.data || [])
                    .filter((reg) => reg.status === 'ACTIVE')
                    .map((reg) => reg.eventId)
            );
            setActiveEventIds(activeIds);
        } catch (err) {
            setFeedback({
                type: 'error',
                text: extractErrorMessage(err, 'Unable to load upcoming events.'),
            });
        } finally {
            setLoading(false);
        }
    }, [user?.id]);

    useEffect(() => {
        loadDashboardData();
    }, [loadDashboardData]);

    const handleRegister = async (eventId) => {
        if (!user?.id) {
            setFeedback({ type: 'error', text: 'Please sign in before registering for an event.' });
            return;
        }

        setRegisteringId(eventId);
        setFeedback({ type: '', text: '' });

        try {
            await api.post('/registrations', {
                eventId,
            });

            setFeedback({
                type: 'success',
                text: 'Successfully registered for the event!',
            });
            await loadDashboardData();
        } catch (err) {
            setFeedback({
                type: 'error',
                text: extractErrorMessage(err, 'Registration failed.'),
            });
        } finally {
            setRegisteringId(null);
        }
    };

    const filteredEvents = useMemo(() => {
        const query = searchQuery.trim().toLowerCase();
        if (!query) return events;
        return events.filter(
            (ev) =>
                (ev.eventName || '').toLowerCase().includes(query) ||
                (ev.description || '').toLowerCase().includes(query) ||
                (ev.eventDate || '').toLowerCase().includes(query)
        );
    }, [events, searchQuery]);

    const totalOpenSpots = useMemo(
        () =>
            events.reduce((sum, ev) => {
                const remaining = Math.max(0, (ev.capacity || 0) - (ev.registeredCount || 0));
                return sum + remaining;
            }, 0),
        [events]
    );

    return (
        <div className="app-shell">
            <Navbar />

            <main className="page-container">
                <section className="page-header">
                    <div>
                        <h1>Upcoming Events</h1>
                        <p className="page-subtitle">
                            Browse available events, check remaining seats, and reserve your spot.
                        </p>
                    </div>
                    <div className="page-header-actions">
                        <Link to="/assistant" className="btn btn-secondary">
                            Ask AI Event Assistant
                        </Link>
                        <Link to="/manage-events" className="btn btn-primary">
                            + Create Event
                        </Link>
                    </div>
                </section>

                <section className="stats-row">
                    <div className="stat-card card">
                        <span className="stat-label">Available Events</span>
                        <strong className="stat-value">{events.length}</strong>
                    </div>
                    <div className="stat-card card">
                        <span className="stat-label">Your Active Registrations</span>
                        <strong className="stat-value">{activeEventIds.size}</strong>
                    </div>
                    <div className="stat-card card">
                        <span className="stat-label">Open Spots Total</span>
                        <strong className="stat-value">{totalOpenSpots}</strong>
                    </div>
                </section>

                {feedback.text && (
                    <div className={`alert ${feedback.type === 'success' ? 'alert-success' : 'alert-error'}`}>
                        {feedback.text}
                    </div>
                )}

                <div className="toolbar">
                    <input
                        type="search"
                        className="search-input"
                        placeholder="Search events by name, description, or date..."
                        value={searchQuery}
                        onChange={(e) => setSearchQuery(e.target.value)}
                    />
                </div>

                {loading ? (
                    <div className="card empty-state">
                        <p>Loading events...</p>
                    </div>
                ) : filteredEvents.length === 0 ? (
                    <div className="card empty-state">
                        <h3>No matching events found</h3>
                        <p>
                            {events.length === 0
                                ? 'No events have been created yet. Create one from Manage Events.'
                                : 'Try clearing or changing your search query.'}
                        </p>
                    </div>
                ) : (
                    <div className="event-grid">
                        {filteredEvents.map((event) => (
                            <EventCard
                                key={event.id}
                                event={event}
                                onRegister={handleRegister}
                                isRegistered={activeEventIds.has(event.id)}
                                registering={registeringId === event.id}
                                currentUserId={user?.id}
                            />
                        ))}
                    </div>
                )}
            </main>
        </div>
    );
}

export default Dashboard;
