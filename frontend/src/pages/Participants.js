import React, { useCallback, useEffect, useState } from 'react';
import { useNavigate, useParams } from 'react-router-dom';
import api, { extractErrorMessage } from '../services/api';
import Navbar from '../components/Navbar';

function Participants() {
    const { id } = useParams();
    const navigate = useNavigate();

    const [events, setEvents] = useState([]);
    const [selectedEventId, setSelectedEventId] = useState(id || '');
    const [participants, setParticipants] = useState([]);
    const [loadingEvents, setLoadingEvents] = useState(true);
    const [loadingParticipants, setLoadingParticipants] = useState(false);
    const [error, setError] = useState('');

    useEffect(() => {
        if (id) {
            setSelectedEventId(id);
        }
    }, [id]);

    useEffect(() => {
        const fetchEvents = async () => {
            setLoadingEvents(true);
            try {
                const res = await api.get('/events/my-events');
                const list = res.data || [];
                setEvents(list);
                if (!id && list.length > 0) {
                    setSelectedEventId(String(list[0].id));
                }
            } catch (err) {
                setError(extractErrorMessage(err, 'Unable to load your created events list.'));
            } finally {
                setLoadingEvents(false);
            }
        };

        fetchEvents();
    }, [id]);

    const fetchParticipants = useCallback(async (eventId) => {
        if (!eventId) {
            setParticipants([]);
            return;
        }
        setLoadingParticipants(true);
        setError('');
        try {
            const res = await api.get(`/events/${eventId}/participants`);
            setParticipants(res.data || []);
        } catch (err) {
            setParticipants([]);
            setError(extractErrorMessage(err, 'Unable to load event participants.'));
        } finally {
            setLoadingParticipants(false);
        }
    }, []);

    useEffect(() => {
        if (selectedEventId) {
            fetchParticipants(selectedEventId);
        }
    }, [selectedEventId, fetchParticipants]);

    const handleEventChange = (e) => {
        const nextId = e.target.value;
        setSelectedEventId(nextId);
        if (nextId) {
            navigate(`/events/${nextId}/participants`, { replace: true });
        }
    };

    const selectedEvent = events.find((ev) => String(ev.id) === String(selectedEventId));

    return (
        <div className="app-shell">
            <Navbar />

            <main className="page-container">
                <section className="page-header">
                    <div>
                        <h1>Event Participants</h1>
                        <p className="page-subtitle">
                            View active registered attendees for events you created.
                        </p>
                    </div>
                </section>

                {error && <div className="alert alert-error">{error}</div>}

                <div className="card selector-card">
                    <div className="form-group">
                        <label htmlFor="participant-event-select">Select Your Event</label>
                        {loadingEvents ? (
                            <p>Loading your events...</p>
                        ) : events.length === 0 ? (
                            <p>You haven&apos;t created any events yet. Create an event in Manage Events to view its participants.</p>
                        ) : (
                            <select
                                id="participant-event-select"
                                value={selectedEventId}
                                onChange={handleEventChange}
                            >
                                {events.map((ev) => (
                                    <option key={ev.id} value={ev.id}>
                                        {ev.eventName} ({ev.eventDate}) — {ev.registeredCount ?? 0}/{ev.capacity}
                                    </option>
                                ))}
                            </select>
                        )}
                    </div>

                    {selectedEvent && (
                        <div className="selected-event-summary">
                            <span>
                                <strong>Date:</strong> {selectedEvent.eventDate}
                            </span>
                            <span>
                                <strong>Capacity:</strong> {participants.length} / {selectedEvent.capacity} registered
                            </span>
                        </div>
                    )}
                </div>

                <section className="card table-card">
                    {loadingParticipants ? (
                        <div className="empty-state">
                            <p>Loading participants...</p>
                        </div>
                    ) : error ? (
                        <div className="empty-state">
                            <h3>Access Restricted</h3>
                            <p>{error}</p>
                        </div>
                    ) : !selectedEventId ? (
                        <div className="empty-state">
                            <p>Select one of your events above to view its participants.</p>
                        </div>
                    ) : participants.length === 0 ? (
                        <div className="empty-state">
                            <h3>No participants registered yet</h3>
                            <p>Users who register for this event will appear here.</p>
                        </div>
                    ) : (
                        <div className="table-responsive">
                            <table className="data-table">
                                <thead>
                                    <tr>
                                        <th>#</th>
                                        <th>Participant Name</th>
                                        <th>Email Address</th>
                                        <th>User ID</th>
                                    </tr>
                                </thead>
                                <tbody>
                                    {participants.map((person, index) => (
                                        <tr key={person.id || index}>
                                            <td>{index + 1}</td>
                                            <td>{person.name}</td>
                                            <td>{person.email}</td>
                                            <td>#{person.id}</td>
                                        </tr>
                                    ))}
                                </tbody>
                            </table>
                        </div>
                    )}
                </section>
            </main>
        </div>
    );
}

export default Participants;
