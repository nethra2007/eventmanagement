import React from 'react';
import { Link } from 'react-router-dom';

function EventCard({
    event,
    onRegister,
    isRegistered = false,
    registering = false,
    currentUserId = null,
}) {
    const registeredCount = event.registeredCount ?? 0;
    const capacity = event.capacity ?? 0;
    const spotsLeft = Math.max(0, capacity - registeredCount);
    const isFull = capacity > 0 && registeredCount >= capacity;
    const isOwner = Boolean(
        currentUserId && event.createdBy && Number(event.createdBy) === Number(currentUserId)
    );

    return (
        <article className="card event-card">
            <div className="event-card-header">
                <h3 className="event-title">{event.eventName}</h3>
                {isRegistered ? (
                    <span className="badge badge-success">Registered</span>
                ) : isFull ? (
                    <span className="badge badge-muted">Full</span>
                ) : (
                    <span className="badge badge-open">{spotsLeft} spots left</span>
                )}
            </div>

            <p className="event-description">{event.description}</p>

            <div className="event-meta">
                <div className="meta-item">
                    <span className="meta-label">Date</span>
                    <span className="meta-value">{event.eventDate || 'TBD'}</span>
                </div>
                <div className="meta-item">
                    <span className="meta-label">Capacity</span>
                    <span className="meta-value">
                        {registeredCount} / {capacity}
                    </span>
                </div>
            </div>

            {event.creatorName && (
                <p className="muted-note" style={{ margin: 0 }}>
                    Organizer: {isOwner ? `${event.creatorName} (You)` : event.creatorName}
                </p>
            )}

            <div className="event-card-actions">
                <button
                    type="button"
                    className="btn btn-primary"
                    onClick={() => onRegister(event.id)}
                    disabled={isRegistered || isFull || registering}
                >
                    {registering
                        ? 'Registering...'
                        : isRegistered
                        ? 'Already Registered'
                        : isFull
                        ? 'Event Full'
                        : 'Register'}
                </button>

                {isOwner && (
                    <Link
                        to={`/events/${event.id}/participants`}
                        className="btn btn-secondary"
                    >
                        Participants
                    </Link>
                )}
            </div>
        </article>
    );
}

export default EventCard;
