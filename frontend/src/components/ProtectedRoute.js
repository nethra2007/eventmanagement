import React from 'react';
import { Navigate } from 'react-router-dom';
import { getStoredUser } from '../services/api';

function ProtectedRoute({ children }) {
    const user = getStoredUser();

    if (!user) {
        return <Navigate to="/login" replace />;
    }

    return children;
}

export default ProtectedRoute;
