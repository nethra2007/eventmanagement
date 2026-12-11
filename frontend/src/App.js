import React from 'react';
import { BrowserRouter, Navigate, Route, Routes } from 'react-router-dom';
import './App.css';
import ProtectedRoute from './components/ProtectedRoute';
import Login from './pages/Login';
import Signup from './pages/Signup';
import Dashboard from './pages/Dashboard';
import ManageEvents from './pages/ManageEvents';
import MyRegistration from './pages/MyRegistration';
import Participants from './pages/Participants';
import Assistant from './pages/Assistant';

function App() {
    return (
        <BrowserRouter>
            <Routes>
                <Route path="/" element={<Navigate to="/dashboard" replace />} />
                <Route path="/login" element={<Login />} />
                <Route path="/signup" element={<Signup />} />

                <Route
                    path="/dashboard"
                    element={
                        <ProtectedRoute>
                            <Dashboard />
                        </ProtectedRoute>
                    }
                />

                <Route
                    path="/manage-events"
                    element={
                        <ProtectedRoute>
                            <ManageEvents />
                        </ProtectedRoute>
                    }
                />

                <Route
                    path="/my-registrations"
                    element={
                        <ProtectedRoute>
                            <MyRegistration />
                        </ProtectedRoute>
                    }
                />

                <Route
                    path="/participants"
                    element={
                        <ProtectedRoute>
                            <Participants />
                        </ProtectedRoute>
                    }
                />

                <Route
                    path="/events/:id/participants"
                    element={
                        <ProtectedRoute>
                            <Participants />
                        </ProtectedRoute>
                    }
                />

                <Route
                    path="/assistant"
                    element={
                        <ProtectedRoute>
                            <Assistant />
                        </ProtectedRoute>
                    }
                />

                <Route path="*" element={<Navigate to="/dashboard" replace />} />
            </Routes>
        </BrowserRouter>
    );
}

export default App;
