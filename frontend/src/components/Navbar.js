import React, { useState } from 'react';
import { NavLink, useNavigate } from 'react-router-dom';
import { getStoredUser } from '../services/api';

function Navbar() {
    const navigate = useNavigate();
    const user = getStoredUser();
    const [menuOpen, setMenuOpen] = useState(false);

    const handleLogout = () => {
        localStorage.removeItem('user');
        navigate('/login');
    };

    const closeMenu = () => setMenuOpen(false);

    return (
        <header className="navbar">
            <div className="navbar-inner">
                <div className="navbar-brand">
                    <span className="brand-mark" aria-hidden="true">EM</span>
                    <div>
                        <h2 className="brand-title">Event Management</h2>
                        <span className="brand-subtitle">Campus &amp; Community Portal</span>
                    </div>
                </div>

                <button
                    type="button"
                    className="nav-toggle"
                    onClick={() => setMenuOpen((prev) => !prev)}
                    aria-label="Toggle navigation menu"
                    aria-expanded={menuOpen}
                >
                    {menuOpen ? 'Close' : 'Menu'}
                </button>

                <nav className={`nav-links ${menuOpen ? 'open' : ''}`}>
                    <NavLink
                        to="/dashboard"
                        onClick={closeMenu}
                        className={({ isActive }) => (isActive ? 'nav-link active' : 'nav-link')}
                    >
                        Events
                    </NavLink>

                    <NavLink
                        to="/my-registrations"
                        onClick={closeMenu}
                        className={({ isActive }) => (isActive ? 'nav-link active' : 'nav-link')}
                    >
                        My Registrations
                    </NavLink>

                    <NavLink
                        to="/manage-events"
                        onClick={closeMenu}
                        className={({ isActive }) => (isActive ? 'nav-link active' : 'nav-link')}
                    >
                        Manage Events
                    </NavLink>

                    <NavLink
                        to="/participants"
                        onClick={closeMenu}
                        className={({ isActive }) => (isActive ? 'nav-link active' : 'nav-link')}
                    >
                        Participants
                    </NavLink>

                    <NavLink
                        to="/assistant"
                        onClick={closeMenu}
                        className={({ isActive }) => (isActive ? 'nav-link active' : 'nav-link')}
                    >
                        AI Assistant
                    </NavLink>

                    <div className="nav-user-group">
                        {user?.name && (
                            <span className="nav-user-pill" title={user.email}>
                                {user.name}
                            </span>
                        )}
                        <button type="button" className="btn btn-outline btn-sm" onClick={handleLogout}>
                            Logout
                        </button>
                    </div>
                </nav>
            </div>
        </header>
    );
}

export default Navbar;
