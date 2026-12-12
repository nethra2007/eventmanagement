import React, { useEffect, useState } from 'react';
import { Link } from 'react-router-dom';
import api, { extractErrorMessage } from '../services/api';
import Navbar from '../components/Navbar';

function ManageEvents() {
    const [events, setEvents] = useState([]);
    const [loading, setLoading] = useState(true);
    const [saving, setSaving] = useState(false);

    const [eventName, setEventName] = useState('');
    const [description, setDescription] = useState('');
    const [eventDate, setEventDate] = useState('');
    const [capacity, setCapacity] = useState('');
    const [editId, setEditId] = useState(null);

    const [feedback, setFeedback] = useState({ type: '', text: '' });

    const getEvents = async () => {
        setLoading(true);
        try {
            const res = await api.get('/events/my-events');
            setEvents(res.data || []);
        } catch (err) {
            setFeedback({
                type: 'error',
                text: extractErrorMessage(err, 'Unable to fetch your events.'),
            });
        } finally {
            setLoading(false);
        }
    };

    useEffect(() => {
        getEvents();
    }, []);

    const clearForm = () => {
        setEventName('');
        setDescription('');
        setEventDate('');
        setCapacity('');
        setEditId(null);
    };

    const handleSubmit = async (e) => {
        e.preventDefault();
        setFeedback({ type: '', text: '' });

        const numericCapacity = Number(capacity);
        if (!Number.isInteger(numericCapacity) || numericCapacity <= 0) {
            setFeedback({ type: 'error', text: 'Capacity must be a positive whole number.' });
            return;
        }

        const eventData = {
            eventName: eventName.trim(),
            description: description.trim(),
            eventDate,
            capacity: numericCapacity,
        };

        setSaving(true);
        try {
            if (editId) {
                await api.put(`/events/${editId}`, eventData);
                setFeedback({ type: 'success', text: 'Event updated successfully!' });
            } else {
                await api.post('/events', eventData);
                setFeedback({ type: 'success', text: 'Event created successfully!' });
            }

            clearForm();
            await getEvents();
        } catch (err) {
            setFeedback({
                type: 'error',
                text: extractErrorMessage(err, 'Unable to save event.'),
            });
        } finally {
            setSaving(false);
        }
    };

    const handleEdit = (event) => {
        setEditId(event.id);
        setEventName(event.eventName || '');
        setDescription(event.description || '');
        setEventDate(event.eventDate || '');
        setCapacity(String(event.capacity || ''));
        setFeedback({ type: '', text: '' });
        window.scrollTo({ top: 0, behavior: 'smooth' });
    };

    const handleDelete = async (event) => {
        const confirmDelete = window.confirm(
            `Are you sure you want to delete "${event.eventName}"? Any associated registrations will also be removed.`
        );
        if (!confirmDelete) return;

        setFeedback({ type: '', text: '' });
        try {
            await api.delete(`/events/${event.id}`);
            if (editId === event.id) {
                clearForm();
            }
            setFeedback({ type: 'success', text: 'Event deleted successfully!' });
            await getEvents();
        } catch (err) {
            setFeedback({
                type: 'error',
                text: extractErrorMessage(err, 'Unable to delete event.'),
            });
        }
    };

    return (
        <div className="app-shell">
            <Navbar />

            <main className="page-container">
                <section className="page-header">
                    <div>
                        <h1>Manage Events</h1>
                        <p className="page-subtitle">
                            Create new events, and edit, delete, or view participants for events you created.
                        </p>
                    </div>
                </section>

                {feedback.text && (
                    <div className={`alert ${feedback.type === 'success' ? 'alert-success' : 'alert-error'}`}>
                        {feedback.text}
                    </div>
                )}

                <div className="split-layout">
                    <section className="card form-panel">
                        <h2>{editId ? 'Edit Event' : 'Create New Event'}</h2>

                        <form onSubmit={handleSubmit} className="form-stack">
                            <div className="form-group">
                                <label htmlFor="event-name">Event Name</label>
                                <input
                                    id="event-name"
                                    type="text"
                                    placeholder="e.g., Spring Coding Hackathon"
                                    value={eventName}
                                    onChange={(e) => setEventName(e.target.value)}
                                    required
                                />
                            </div>

                            <div className="form-group">
                                <label htmlFor="event-description">Description</label>
                                <textarea
                                    id="event-description"
                                    rows="4"
                                    placeholder="Describe the event, schedule highlights, or eligibility..."
                                    value={description}
                                    onChange={(e) => setDescription(e.target.value)}
                                    required
                                />
                            </div>

                            <div className="form-row-2">
                                <div className="form-group">
                                    <label htmlFor="event-date">Event Date</label>
                                    <input
                                        id="event-date"
                                        type="date"
                                        value={eventDate}
                                        onChange={(e) => setEventDate(e.target.value)}
                                        required
                                    />
                                </div>

                                <div className="form-group">
                                    <label htmlFor="event-capacity">Capacity</label>
                                    <input
                                        id="event-capacity"
                                        type="number"
                                        placeholder="e.g., 50"
                                        value={capacity}
                                        onChange={(e) => setCapacity(e.target.value)}
                                        min="1"
                                        required
                                    />
                                </div>
                            </div>

                            <div className="form-actions">
                                <button type="submit" className="btn btn-primary" disabled={saving}>
                                    {saving
                                        ? 'Saving...'
                                        : editId
                                        ? 'Update Event'
                                        : 'Create Event'}
                                </button>

                                {editId && (
                                    <button type="button" className="btn btn-secondary" onClick={clearForm}>
                                        Cancel Edit
                                    </button>
                                )}
                            </div>
                        </form>
                    </section>

                    <section className="list-panel">
                        <div className="section-heading">
                            <h2>My Created Events ({events.length})</h2>
                        </div>

                        {loading ? (
                            <div className="card empty-state">
                                <p>Loading your events...</p>
                            </div>
                        ) : events.length === 0 ? (
                            <div className="card empty-state">
                                <p>You haven&apos;t created any events yet. Use the form to create your first event.</p>
                            </div>
                        ) : (
                            <div className="stack-list">
                                {events.map((event) => (
                                    <article key={event.id} className="card manage-event-item">
                                        <div className="event-card-header">
                                            <h3>{event.eventName}</h3>
                                            <span className="badge badge-open">
                                                {event.registeredCount ?? 0} / {event.capacity} registered
                                            </span>
                                        </div>

                                        <p className="event-description">{event.description}</p>

                                        <div className="event-meta">
                                            <div className="meta-item">
                                                <span className="meta-label">Date</span>
                                                <span className="meta-value">{event.eventDate}</span>
                                            </div>
                                            <div className="meta-item">
                                                <span className="meta-label">Capacity</span>
                                                <span className="meta-value">{event.capacity}</span>
                                            </div>
                                        </div>

                                        <div className="event-card-actions">
                                            <button
                                                type="button"
                                                className="btn btn-secondary btn-sm"
                                                onClick={() => handleEdit(event)}
                                            >
                                                Edit
                                            </button>

                                            <Link
                                                to={`/events/${event.id}/participants`}
                                                className="btn btn-secondary btn-sm"
                                            >
                                                View Participants
                                            </Link>

                                            <button
                                                type="button"
                                                className="btn btn-danger btn-sm"
                                                onClick={() => handleDelete(event)}
                                            >
                                                Delete
                                            </button>
                                        </div>
                                    </article>
                                ))}
                            </div>
                        )}
                    </section>
                </div>
            </main>
        </div>
    );
}

export default ManageEvents;
