
import React, { useState } from 'react';
import api from '../services/api';
import { Link, useNavigate } from 'react-router-dom';

export default function Login() {

    const [email, setEmail] = useState("");
    const [password, setPass] = useState("");

    const navigate = useNavigate();

    const handleSubmit = (e) => {
        e.preventDefault();

        api.post('/auth/login', { email, password })
            .then(res => {
                alert("Login Successfully");

                localStorage.setItem(
                    "user",
                    JSON.stringify(res.data)
                );

                navigate('/dashboard');
            })
            .catch(err => {
                alert(err.response?.data?.message || "Login failed");
            });
    };

    return (
        <div>
            <h2>Login</h2>

            <form onSubmit={handleSubmit}>

                <label>Email:</label><br />
                <input
                    type="email"
                    onChange={(e) => setEmail(e.target.value)}
                    required
                />

                <br />

                <label>Password:</label><br />
                <input
                    type="password"
                    onChange={(e) => setPass(e.target.value)}
                    required
                />

                <br />

                <button type="submit">Login</button>

            </form>

            <p>
                Don't have an account?
                <Link to="/signup"> Sign Up</Link>
            </p>
        </div>
    );
}
