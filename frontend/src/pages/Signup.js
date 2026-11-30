
import React, { useState } from 'react';
import api from '../services/api';
import { Link, useNavigate } from 'react-router-dom';

export default function Signup() {

    const [name, setName] = useState("");
    const [email, setEmail] = useState("");
    const [password, setPass] = useState("");

    const navigate = useNavigate();

    const handleSubmit = (e) => {
        e.preventDefault();

        api.post('/auth/signup', { name, email, password })
            .then(res => {
                alert("User Created Successfully");
                navigate('/login');
            })
            .catch(err => {
                alert(err.response?.data?.message || "Signup failed");
            });
    };

    return (
        <div>
            <h2>Sign Up</h2>

            <form onSubmit={handleSubmit}>

                <label>Name:</label><br />
                <input
                    type="text"
                    onChange={(e) => setName(e.target.value)}
                    required
                />

                <br />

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

                <button type="submit">Sign Up</button>

            </form>

            <p>
                Already have an account?
                <Link to="/login"> Login</Link>
            </p>
        </div>
    );
}
