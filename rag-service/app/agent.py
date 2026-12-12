import os
import re
import time
import uuid
from collections import defaultdict
from dataclasses import dataclass, field
from pathlib import Path
from typing import Any, Dict, List, Optional, Set, Tuple

import httpx
from dotenv import load_dotenv
from google import genai
from google.genai import types

from app.rag import ConfigurationError, EventRAGPipeline


BASE_DIR = Path(__file__).resolve().parent.parent
load_dotenv(BASE_DIR / ".env")

AFFIRMATIVE_RE = re.compile(
    r"^(yes|y|yeah|yep|yup|sure|ok|okay|confirm|confirmed|proceed|go ahead|do it|please proceed|confirm action)\b[.!]?$",
    re.IGNORECASE,
)
NEGATIVE_RE = re.compile(
    r"^(no|n|nope|cancel|stop|abort|never mind|nevermind|don't|do not)\b[.!]?$",
    re.IGNORECASE,
)


@dataclass
class PendingAction:
    action_id: str
    user_id: int
    tool_name: str
    summary: str
    details: Dict[str, Any]
    arguments: Dict[str, Any]
    created_at: float = field(default_factory=time.time)


class EventManagementAgent:
    """
    Tool-calling AI Agent built on top of the existing Spring Boot APIs and EventRAGPipeline.
    Uses Gemini function calling for dynamic tool selection and enforces explicit user
    confirmation before executing any data-changing operation.
    """

    PENDING_TTL_SECONDS = 900  # 15 minutes
    MAX_TOOL_ROUNDS = 6

    def __init__(self, rag_pipeline: EventRAGPipeline) -> None:
        self.rag_pipeline = rag_pipeline
        self.spring_boot_url = os.getenv(
            "SPRING_BOOT_BASE_URL", "http://localhost:8080"
        ).rstrip("/")
        self.pending_actions: Dict[str, PendingAction] = {}

    def _get_genai_client(self) -> genai.Client:
        load_dotenv(BASE_DIR / ".env", override=True)
        api_key = os.getenv("GEMINI_API_KEY", "").strip()
        if not api_key or api_key == "your_api_key_here":
            raise ConfigurationError(
                "Gemini API key is not configured. Please set GEMINI_API_KEY in rag-service/.env."
            )
        return genai.Client(api_key=api_key)

    def _cleanup_expired_actions(self) -> None:
        now = time.time()
        expired = [
            aid
            for aid, act in self.pending_actions.items()
            if now - act.created_at > self.PENDING_TTL_SECONDS
        ]
        for aid in expired:
            self.pending_actions.pop(aid, None)

    def _backend_request(
        self,
        method: str,
        path: str,
        json_body: Optional[Dict[str, Any]] = None,
        auth_token: str = "",
    ) -> Tuple[bool, int, Any]:
        url = f"{self.spring_boot_url}{path}"
        headers = {}
        if auth_token:
            headers["Authorization"] = auth_token
        try:
            with httpx.Client(timeout=15.0) as client:
                resp = client.request(method, url, json=json_body, headers=headers)
            data: Any
            try:
                data = resp.json()
            except Exception:
                data = resp.text
            return resp.is_success, resp.status_code, data
        except httpx.RequestError as exc:
            return (
                False,
                503,
                {"message": f"Unable to reach Spring Boot backend at {self.spring_boot_url}: {exc}"},
            )

    @staticmethod
    def _extract_error(data: Any, status_code: int) -> str:
        if isinstance(data, dict) and data.get("message"):
            return str(data["message"])
        if isinstance(data, str) and data.strip():
            return data.strip()
        return f"Backend request failed with status {status_code}"

    @staticmethod
    def _enrich_event(ev: Dict[str, Any]) -> Dict[str, Any]:
        capacity = int(ev.get("capacity") or 0)
        registered = int(ev.get("registeredCount") or 0)
        remaining = max(0, capacity - registered)
        return {
            "id": ev.get("id"),
            "eventName": ev.get("eventName"),
            "description": ev.get("description"),
            "eventDate": ev.get("eventDate"),
            "capacity": capacity,
            "registeredCount": registered,
            "remainingSpots": remaining,
            "isFull": capacity > 0 and registered >= capacity,
        }

    def _build_tool_declarations(self) -> List[types.FunctionDeclaration]:
        return [
            types.FunctionDeclaration(
                name="get_all_events",
                description=(
                    "Retrieve all upcoming events from the Event Management System database, "
                    "including id, name, description, date, capacity, registered count, and remaining spots."
                ),
                parameters_json_schema={"type": "object", "properties": {}},
            ),
            types.FunctionDeclaration(
                name="get_event_details",
                description="Retrieve full details for a single event by its numeric event ID.",
                parameters_json_schema={
                    "type": "object",
                    "properties": {
                        "event_id": {"type": "integer", "description": "Numeric ID of the event"}
                    },
                    "required": ["event_id"],
                },
            ),
            types.FunctionDeclaration(
                name="search_events",
                description=(
                    "Search and filter events by keyword (matching event name or description), "
                    "date range (YYYY-MM-DD), or availability (only events with open seats)."
                ),
                parameters_json_schema={
                    "type": "object",
                    "properties": {
                        "query": {
                            "type": "string",
                            "description": "Optional keyword or topic to match in event name or description",
                        },
                        "date_from": {
                            "type": "string",
                            "description": "Optional start date filter in YYYY-MM-DD format",
                        },
                        "date_to": {
                            "type": "string",
                            "description": "Optional end date filter in YYYY-MM-DD format",
                        },
                        "only_available": {
                            "type": "boolean",
                            "description": "If true, only return events that still have open spots",
                        },
                    },
                },
            ),
            types.FunctionDeclaration(
                name="get_my_registrations",
                description=(
                    "Retrieve the currently logged-in user's event registrations, including registration ID, "
                    "event name, date, and status (ACTIVE or CANCELLED)."
                ),
                parameters_json_schema={"type": "object", "properties": {}},
            ),
            types.FunctionDeclaration(
                name="get_event_participants",
                description=(
                    "Retrieve the active registered participants list and count for a specific event ID."
                ),
                parameters_json_schema={
                    "type": "object",
                    "properties": {
                        "event_id": {"type": "integer", "description": "Numeric ID of the event"}
                    },
                    "required": ["event_id"],
                },
            ),
            types.FunctionDeclaration(
                name="search_event_documents",
                description=(
                    "Search uploaded event PDF documents (brochures, schedules, venues, FAQs) using "
                    "the existing RAG vector store. Returns matching excerpts with document names and page numbers."
                ),
                parameters_json_schema={
                    "type": "object",
                    "properties": {
                        "query": {
                            "type": "string",
                            "description": "Search query for event brochures, schedules, venues, or FAQs",
                        }
                    },
                    "required": ["query"],
                },
            ),
            types.FunctionDeclaration(
                name="get_event_guidelines",
                description=(
                    "Retrieve official event rules, guidelines, eligibility, registration instructions, "
                    "or policies from uploaded event PDF documents using the existing RAG pipeline."
                ),
                parameters_json_schema={
                    "type": "object",
                    "properties": {
                        "topic": {
                            "type": "string",
                            "description": "Event name or guideline topic (e.g., 'coding competition rules')",
                        }
                    },
                    "required": ["topic"],
                },
            ),
            types.FunctionDeclaration(
                name="get_event_recommendations",
                description=(
                    "Fetch available events and the logged-in user's current active registrations so "
                    "suitable events can be compared and recommended based on the user's interests."
                ),
                parameters_json_schema={
                    "type": "object",
                    "properties": {
                        "interests": {
                            "type": "string",
                            "description": "User's stated interests, skills, or preferred event types",
                        }
                    },
                    "required": ["interests"],
                },
            ),
            types.FunctionDeclaration(
                name="register_for_event",
                description=(
                    "Stage a registration request for the logged-in user for a specific event ID. "
                    "Always requires explicit user confirmation before executing."
                ),
                parameters_json_schema={
                    "type": "object",
                    "properties": {
                        "event_id": {
                            "type": "integer",
                            "description": "Numeric ID of the event to register for",
                        }
                    },
                    "required": ["event_id"],
                },
            ),
            types.FunctionDeclaration(
                name="cancel_registration",
                description=(
                    "Stage a request to cancel one of the logged-in user's active registrations by registration ID. "
                    "Always requires explicit user confirmation before executing."
                ),
                parameters_json_schema={
                    "type": "object",
                    "properties": {
                        "registration_id": {
                            "type": "integer",
                            "description": "Numeric ID of the registration to cancel",
                        }
                    },
                    "required": ["registration_id"],
                },
            ),
            types.FunctionDeclaration(
                name="update_event",
                description=(
                    "Stage an update to an existing event's details (name, description, date, or capacity). "
                    "Always requires explicit user confirmation before executing."
                ),
                parameters_json_schema={
                    "type": "object",
                    "properties": {
                        "event_id": {"type": "integer", "description": "Numeric ID of the event to update"},
                        "event_name": {"type": "string", "description": "New event name (optional)"},
                        "description": {"type": "string", "description": "New description (optional)"},
                        "event_date": {"type": "string", "description": "New date in YYYY-MM-DD (optional)"},
                        "capacity": {"type": "integer", "description": "New capacity > 0 (optional)"},
                    },
                    "required": ["event_id"],
                },
            ),
            types.FunctionDeclaration(
                name="delete_event",
                description=(
                    "Stage deletion of an existing event by ID. "
                    "Always requires explicit user confirmation before executing."
                ),
                parameters_json_schema={
                    "type": "object",
                    "properties": {
                        "event_id": {"type": "integer", "description": "Numeric ID of the event to delete"}
                    },
                    "required": ["event_id"],
                },
            ),
        ]

    def _execute_tool(
        self,
        tool_name: str,
        args: Dict[str, Any],
        user_id: int,
        auth_token: str,
        cited_pages: Dict[str, Set[int]],
        pending_holder: List[Dict[str, Any]],
    ) -> Dict[str, Any]:
        if tool_name == "get_all_events":
            ok, status, data = self._backend_request("GET", "/events", auth_token=auth_token)
            if not ok:
                return {"error": self._extract_error(data, status)}
            events = [self._enrich_event(ev) for ev in (data or [])]
            return {"events": events, "totalEvents": len(events)}

        if tool_name == "get_event_details":
            event_id = int(args["event_id"])
            ok, status, data = self._backend_request("GET", f"/events/{event_id}")
            if not ok:
                return {"error": self._extract_error(data, status)}
            return {"event": self._enrich_event(data)}

        if tool_name == "search_events":
            ok, status, data = self._backend_request("GET", "/events")
            if not ok:
                return {"error": self._extract_error(data, status)}
            query = str(args.get("query") or "").strip().lower()
            date_from = str(args.get("date_from") or "").strip()
            date_to = str(args.get("date_to") or "").strip()
            only_available = bool(args.get("only_available", False))

            matches = []
            for raw in data or []:
                ev = self._enrich_event(raw)
                haystack = f"{ev.get('eventName', '')} {ev.get('description', '')}".lower()
                if query and query not in haystack:
                    continue
                ev_date = str(ev.get("eventDate") or "")
                if date_from and ev_date and ev_date < date_from:
                    continue
                if date_to and ev_date and ev_date > date_to:
                    continue
                if only_available and ev["isFull"]:
                    continue
                matches.append(ev)
            return {"events": matches, "matchCount": len(matches)}

        if tool_name == "get_my_registrations":
            ok, status, data = self._backend_request(
                "GET", "/registrations/my-registrations", auth_token=auth_token
            )
            if not ok:
                return {"error": self._extract_error(data, status)}
            regs = data or []
            active = [r for r in regs if r.get("status") == "ACTIVE"]
            return {
                "registrations": regs,
                "totalRegistrations": len(regs),
                "activeCount": len(active),
            }

        if tool_name == "get_event_participants":
            event_id = int(args["event_id"])
            ok, status, data = self._backend_request(
                "GET", f"/events/{event_id}/participants", auth_token=auth_token
            )
            if not ok:
                return {"error": self._extract_error(data, status)}
            participants = data or []
            return {
                "eventId": event_id,
                "participantCount": len(participants),
                "participants": [
                    {"id": p.get("id"), "name": p.get("name"), "email": p.get("email")}
                    for p in participants
                ],
            }

        if tool_name in ("search_event_documents", "get_event_guidelines"):
            raw_query = (
                str(args.get("query") or "")
                if tool_name == "search_event_documents"
                else f"rules guidelines policies instructions {args.get('topic') or ''}"
            ).strip()
            if not raw_query:
                return {"found": False, "excerpts": [], "uploadedDocuments": []}

            docs_info = self.rag_pipeline.list_documents()
            chunks = self.rag_pipeline._retrieve_relevant_chunks(raw_query, top_k=5)
            for chunk in chunks:
                cited_pages[chunk["documentName"]].add(int(chunk["pageNumber"]))

            return {
                "found": len(chunks) > 0,
                "uploadedDocuments": [
                    d["documentName"] for d in docs_info.get("documents", [])
                ],
                "excerpts": [
                    {
                        "documentName": c["documentName"],
                        "pageNumber": c["pageNumber"],
                        "text": c["text"],
                    }
                    for c in chunks
                ],
            }

        if tool_name == "get_event_recommendations":
            interests = str(args.get("interests") or "").strip()
            ev_ok, ev_status, ev_data = self._backend_request("GET", "/events", auth_token=auth_token)
            if not ev_ok:
                return {"error": self._extract_error(ev_data, ev_status)}
            reg_ok, _, reg_data = self._backend_request(
                "GET", "/registrations/my-registrations", auth_token=auth_token
            )
            active_event_ids = set()
            if reg_ok and isinstance(reg_data, list):
                active_event_ids = {
                    r.get("eventId") for r in reg_data if r.get("status") == "ACTIVE"
                }

            events = []
            for raw in ev_data or []:
                enriched = self._enrich_event(raw)
                enriched["alreadyRegisteredByUser"] = enriched["id"] in active_event_ids
                events.append(enriched)

            return {
                "interests": interests,
                "events": events,
                "note": "Compare suitability, open spots, and whether the user is already registered.",
            }

        if tool_name == "register_for_event":
            event_id = int(args["event_id"])
            ok, status, ev_data = self._backend_request("GET", f"/events/{event_id}", auth_token=auth_token)
            if not ok:
                return {"error": self._extract_error(ev_data, status)}
            ev = self._enrich_event(ev_data)

            reg_ok, _, reg_data = self._backend_request(
                "GET", "/registrations/my-registrations", auth_token=auth_token
            )
            if reg_ok and isinstance(reg_data, list):
                already = any(
                    r.get("eventId") == event_id and r.get("status") == "ACTIVE"
                    for r in reg_data
                )
                if already:
                    return {"error": f"You are already actively registered for '{ev['eventName']}'."}
            if ev["isFull"]:
                return {"error": f"'{ev['eventName']}' is currently full ({ev['registeredCount']}/{ev['capacity']})."}

            action = self._stage_pending_action(
                user_id=user_id,
                tool_name="register_for_event",
                summary=f"Register for event '{ev['eventName']}' (ID #{event_id}) on {ev['eventDate']}",
                details={
                    "eventId": event_id,
                    "eventName": ev["eventName"],
                    "eventDate": ev["eventDate"],
                    "remainingSpots": ev["remainingSpots"],
                },
                arguments={"event_id": event_id},
            )
            pending_holder.append(action)
            return {
                "status": "CONFIRMATION_REQUIRED",
                "message": "Explicit user confirmation is required before completing registration.",
                "pendingAction": action,
            }

        if tool_name == "cancel_registration":
            registration_id = int(args["registration_id"])
            reg_ok, reg_status, reg_data = self._backend_request(
                "GET", "/registrations/my-registrations", auth_token=auth_token
            )
            if not reg_ok:
                return {"error": self._extract_error(reg_data, reg_status)}

            target = next(
                (r for r in (reg_data or []) if int(r.get("id", -1)) == registration_id),
                None,
            )
            if not target:
                return {
                    "error": (
                        f"Registration #{registration_id} was not found among your registrations. "
                        "You can only cancel your own registrations."
                    )
                }
            if target.get("status") == "CANCELLED":
                return {"error": f"Registration #{registration_id} for '{target.get('eventName')}' is already cancelled."}

            action = self._stage_pending_action(
                user_id=user_id,
                tool_name="cancel_registration",
                summary=f"Cancel registration #{registration_id} for '{target.get('eventName')}'",
                details={
                    "registrationId": registration_id,
                    "eventId": target.get("eventId"),
                    "eventName": target.get("eventName"),
                    "eventDate": target.get("eventDate"),
                },
                arguments={"registration_id": registration_id},
            )
            pending_holder.append(action)
            return {
                "status": "CONFIRMATION_REQUIRED",
                "message": "Explicit user confirmation is required before cancelling registration.",
                "pendingAction": action,
            }

        if tool_name == "update_event":
            event_id = int(args["event_id"])
            ok, status, ev_data = self._backend_request("GET", f"/events/{event_id}", auth_token=auth_token)
            if not ok:
                return {"error": self._extract_error(ev_data, status)}
            if ev_data.get("createdBy") != user_id:
                return {"error": "You are not authorized to update an event created by another user."}

            new_name = (args.get("event_name") or "").strip() or ev_data.get("eventName")
            new_desc = (args.get("description") or "").strip() or ev_data.get("description")
            new_date = (args.get("event_date") or "").strip() or ev_data.get("eventDate")
            raw_cap = args.get("capacity")
            new_cap = int(raw_cap) if raw_cap and int(raw_cap) > 0 else int(ev_data.get("capacity") or 1)

            action = self._stage_pending_action(
                user_id=user_id,
                tool_name="update_event",
                summary=f"Update event #{event_id} ('{ev_data.get('eventName')}')",
                details={
                    "eventId": event_id,
                    "eventName": new_name,
                    "description": new_desc,
                    "eventDate": new_date,
                    "capacity": new_cap,
                },
                arguments={
                    "event_id": event_id,
                    "eventName": new_name,
                    "description": new_desc,
                    "eventDate": new_date,
                    "capacity": new_cap,
                },
            )
            pending_holder.append(action)
            return {
                "status": "CONFIRMATION_REQUIRED",
                "message": "Explicit user confirmation is required before updating the event.",
                "pendingAction": action,
            }

        if tool_name == "delete_event":
            event_id = int(args["event_id"])
            ok, status, ev_data = self._backend_request("GET", f"/events/{event_id}", auth_token=auth_token)
            if not ok:
                return {"error": self._extract_error(ev_data, status)}
            if ev_data.get("createdBy") != user_id:
                return {"error": "You are not authorized to delete an event created by another user."}

            action = self._stage_pending_action(
                user_id=user_id,
                tool_name="delete_event",
                summary=f"Delete event #{event_id} ('{ev_data.get('eventName')}') and its registrations",
                details={
                    "eventId": event_id,
                    "eventName": ev_data.get("eventName"),
                    "eventDate": ev_data.get("eventDate"),
                },
                arguments={"event_id": event_id},
            )
            pending_holder.append(action)
            return {
                "status": "CONFIRMATION_REQUIRED",
                "message": "Explicit user confirmation is required before deleting the event.",
                "pendingAction": action,
            }

        return {"error": f"Unknown tool: {tool_name}"}

    def _stage_pending_action(
        self,
        user_id: int,
        tool_name: str,
        summary: str,
        details: Dict[str, Any],
        arguments: Dict[str, Any],
    ) -> Dict[str, Any]:
        self._cleanup_expired_actions()
        action_id = uuid.uuid4().hex[:12]
        pending = PendingAction(
            action_id=action_id,
            user_id=user_id,
            tool_name=tool_name,
            summary=summary,
            details=details,
            arguments=arguments,
        )
        self.pending_actions[action_id] = pending
        return {
            "actionId": action_id,
            "toolName": tool_name,
            "summary": summary,
            "details": details,
        }

    def confirm_action(
        self,
        action_id: str,
        decision: str,
        user_id: int,
        auth_token: str = "",
    ) -> Dict[str, Any]:
        self._cleanup_expired_actions()
        pending = self.pending_actions.get(action_id)
        if not pending:
            raise ValueError("This pending action was not found or has expired.")
        if pending.user_id != user_id:
            raise PermissionError("You are not authorized to confirm another user's pending action.")

        normalized = decision.strip().lower()
        if normalized not in ("confirm", "cancel"):
            raise ValueError("Decision must be 'confirm' or 'cancel'.")

        self.pending_actions.pop(action_id, None)

        if normalized == "cancel":
            return {
                "answer": f"Cancelled the requested action: {pending.summary}. No changes were made.",
                "executed": False,
                "toolsUsed": [pending.tool_name],
                "foundInDocuments": False,
                "sources": [],
                "pendingAction": None,
            }

        # Execute the confirmed mutating operation against Spring Boot
        if pending.tool_name == "register_for_event":
            event_id = pending.arguments["event_id"]
            ok, status, data = self._backend_request(
                "POST",
                "/registrations",
                json_body={"eventId": event_id},
                auth_token=auth_token,
            )
            if not ok:
                msg = self._extract_error(data, status)
                return {
                    "answer": f"Registration could not be completed: {msg}",
                    "executed": False,
                    "toolsUsed": ["register_for_event"],
                    "foundInDocuments": False,
                    "sources": [],
                    "pendingAction": None,
                }
            reg_id = data.get("id") if isinstance(data, dict) else None
            return {
                "answer": (
                    f"Confirmed! You are now registered for {pending.details.get('eventName')} "
                    f"(Registration ID #{reg_id}, Status: ACTIVE)."
                ),
                "executed": True,
                "toolsUsed": ["register_for_event"],
                "foundInDocuments": False,
                "sources": [],
                "pendingAction": None,
            }

        if pending.tool_name == "cancel_registration":
            registration_id = pending.arguments["registration_id"]
            ok, status, data = self._backend_request(
                "PUT",
                f"/registrations/{registration_id}/cancel",
                auth_token=auth_token,
            )
            if not ok:
                msg = self._extract_error(data, status)
                return {
                    "answer": f"Could not cancel registration #{registration_id}: {msg}",
                    "executed": False,
                    "toolsUsed": ["cancel_registration"],
                    "foundInDocuments": False,
                    "sources": [],
                    "pendingAction": None,
                }
            return {
                "answer": (
                    f"Confirmed! Registration #{registration_id} for "
                    f"{pending.details.get('eventName')} has been cancelled."
                ),
                "executed": True,
                "toolsUsed": ["cancel_registration"],
                "foundInDocuments": False,
                "sources": [],
                "pendingAction": None,
            }

        if pending.tool_name == "update_event":
            event_id = pending.arguments["event_id"]
            payload = {
                "eventName": pending.arguments["eventName"],
                "description": pending.arguments["description"],
                "eventDate": pending.arguments["eventDate"],
                "capacity": pending.arguments["capacity"],
            }
            ok, status, data = self._backend_request(
                "PUT", f"/events/{event_id}", json_body=payload, auth_token=auth_token
            )
            if not ok:
                msg = self._extract_error(data, status)
                return {
                    "answer": f"Could not update event #{event_id}: {msg}",
                    "executed": False,
                    "toolsUsed": ["update_event"],
                    "foundInDocuments": False,
                    "sources": [],
                    "pendingAction": None,
                }
            return {
                "answer": f"Confirmed! Event #{event_id} ('{payload['eventName']}') has been updated.",
                "executed": True,
                "toolsUsed": ["update_event"],
                "foundInDocuments": False,
                "sources": [],
                "pendingAction": None,
            }

        if pending.tool_name == "delete_event":
            event_id = pending.arguments["event_id"]
            ok, status, data = self._backend_request(
                "DELETE", f"/events/{event_id}", auth_token=auth_token
            )
            if not ok:
                msg = self._extract_error(data, status)
                return {
                    "answer": f"Could not delete event #{event_id}: {msg}",
                    "executed": False,
                    "toolsUsed": ["delete_event"],
                    "foundInDocuments": False,
                    "sources": [],
                    "pendingAction": None,
                }
            return {
                "answer": f"Confirmed! Event #{event_id} ('{pending.details.get('eventName')}') has been deleted.",
                "executed": True,
                "toolsUsed": ["delete_event"],
                "foundInDocuments": False,
                "sources": [],
                "pendingAction": None,
            }

        raise ValueError(f"Unsupported pending action type: {pending.tool_name}")

    def run_chat(
        self,
        message: str,
        user_id: int,
        user_name: str = "",
        user_email: str = "",
        auth_token: str = "",
        history: Optional[List[Dict[str, str]]] = None,
        pending_action_id: Optional[str] = None,
    ) -> Dict[str, Any]:
        cleaned = (message or "").strip()
        if not cleaned:
            raise ValueError("Message cannot be empty.")

        # Support conversational confirmation/cancellation when a pendingActionId is active
        if pending_action_id and pending_action_id in self.pending_actions:
            if AFFIRMATIVE_RE.match(cleaned):
                return self.confirm_action(pending_action_id, "confirm", user_id, auth_token=auth_token)
            if NEGATIVE_RE.match(cleaned):
                return self.confirm_action(pending_action_id, "cancel", user_id, auth_token=auth_token)

        client = self._get_genai_client()
        tools = [types.Tool(function_declarations=self._build_tool_declarations())]

        system_instruction = (
            "You are the intelligent AI Event Agent for an Event Management System.\n"
            f"Current authenticated user: Name='{user_name}', Email='{user_email}', UserID={user_id}.\n"
            "Your job is to understand the user's request and dynamically choose the right tool(s):\n"
            "- Use get_all_events, get_event_details, or search_events for live events, dates, capacity, and availability.\n"
            "- Use get_my_registrations to check the logged-in user's registrations and explain their status.\n"
            "- Use get_event_participants to check participants for a specific event.\n"
            "- Use search_event_documents or get_event_guidelines for brochures, venues, schedules, rules, policies, and FAQs from uploaded PDFs.\n"
            "- Use get_event_recommendations when asked for suggestions or event comparisons tailored to user interests.\n"
            "- For general conceptual/preparation questions (e.g., 'What is a hackathon?'), answer directly without forcing unnecessary tools.\n"
            "- For data-changing actions (register_for_event, cancel_registration, update_event, delete_event), call the staging tool so the system verifies details and asks for explicit confirmation. Never claim a mutation succeeded unless it was explicitly confirmed and executed.\n"
            "- Never invent event dates, venues, capacities, registration statuses, or document references. Only cite document names and page numbers returned by document tools.\n"
            "- Keep answers concise, accurate, and helpful."
        )

        contents: List[types.Content] = []
        if history:
            for item in history[-8:]:
                role = "model" if item.get("role") == "assistant" else "user"
                text = (item.get("content") or "").strip()
                if text:
                    contents.append(
                        types.Content(role=role, parts=[types.Part.from_text(text=text)])
                    )
        contents.append(types.Content(role="user", parts=[types.Part.from_text(text=cleaned)]))

        config = types.GenerateContentConfig(
            system_instruction=system_instruction,
            tools=tools,
            automatic_function_calling=types.AutomaticFunctionCallingConfig(disable=True),
            temperature=0.2,
        )

        tools_used: List[str] = []
        cited_pages: Dict[str, Set[int]] = defaultdict(set)
        pending_holder: List[Dict[str, Any]] = []
        final_text = ""

        for _ in range(self.MAX_TOOL_ROUNDS):
            response = None
            last_exc: Optional[Exception] = None
            for attempt in range(2):
                try:
                    response = client.models.generate_content(
                        model=self.rag_pipeline.generation_model,
                        contents=contents,
                        config=config,
                    )
                    break
                except ConfigurationError:
                    raise
                except Exception as exc:
                    last_exc = exc
                    if attempt == 0:
                        time.sleep(0.5)
                        continue
                    raise last_exc

            function_calls = getattr(response, "function_calls", None) or []
            if not function_calls:
                final_text = (response.text or "").strip()
                break

            # Append model turn (including function calls / thought signatures)
            if response.candidates and response.candidates[0].content:
                contents.append(response.candidates[0].content)

            tool_response_parts: List[types.Part] = []
            for fc in function_calls:
                tool_name = fc.name
                tool_args = dict(fc.args) if fc.args else {}
                if tool_name not in tools_used:
                    tools_used.append(tool_name)

                result = self._execute_tool(
                    tool_name=tool_name,
                    args=tool_args,
                    user_id=user_id,
                    auth_token=auth_token,
                    cited_pages=cited_pages,
                    pending_holder=pending_holder,
                )
                tool_response_parts.append(
                    types.Part.from_function_response(
                        name=tool_name,
                        response=result,
                    )
                )

            contents.append(types.Content(role="user", parts=tool_response_parts))

        if not final_text:
            if pending_holder:
                final_text = (
                    f"Please confirm if you would like me to proceed: {pending_holder[-1]['summary']}."
                )
            else:
                final_text = "I completed checking your request, but could not format a response. Please try again."

        sources = [
            {"documentName": doc_name, "pages": sorted(pages)}
            for doc_name, pages in sorted(cited_pages.items())
        ]

        return {
            "answer": final_text,
            "toolsUsed": tools_used,
            "foundInDocuments": len(sources) > 0,
            "sources": sources,
            "pendingAction": pending_holder[-1] if pending_holder else None,
        }
