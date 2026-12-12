import axios from 'axios';

const api = axios.create({
    baseURL: 'http://localhost:8080',
});

export function getStoredUser() {
    try {
        const raw = localStorage.getItem('user');
        if (!raw) return null;
        const parsed = JSON.parse(raw);
        return parsed && parsed.id && parsed.token ? parsed : null;
    } catch {
        return null;
    }
}

api.interceptors.request.use((config) => {
    const user = getStoredUser();
    if (user?.token) {
        config.headers = config.headers || {};
        if (!config.headers.Authorization) {
            config.headers.Authorization = `Bearer ${user.token}`;
        }
    }
    return config;
});

api.interceptors.response.use(
    (response) => response,
    (error) => {
        const status = error?.response?.status;
        const requestUrl = error?.config?.url || '';
        if (status === 401 && !requestUrl.startsWith('/auth/')) {
            localStorage.removeItem('user');
            if (window.location.pathname !== '/login' && window.location.pathname !== '/signup') {
                window.location.assign('/login');
            }
        }
        return Promise.reject(error);
    }
);

export function extractErrorMessage(err, fallback = 'Something went wrong') {
    const data = err?.response?.data;
    if (typeof data === 'string' && data.trim()) {
        return data;
    }
    if (data?.message) {
        return data.message;
    }
    if (data?.detail) {
        return data.detail;
    }
    if (err?.message === 'Network Error') {
        return 'Unable to reach the server. Please make sure the Spring Boot backend is running on port 8080.';
    }
    return fallback;
}

export default api;
