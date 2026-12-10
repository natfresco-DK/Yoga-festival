const activityList = document.querySelector("#activity-list");
const participantList = document.querySelector("#participant-list");
const cancelledList = document.querySelector("#cancelled-list");
const waitlistList = document.querySelector("#waitlist-list");
const selectedActivityLabel = document.querySelector("#selected-activity-label");
const message = document.querySelector("#organizer-message");

const refreshIntervalMs = 15000;
let activities = [];
let selectedActivityId = null;
let participantRequestId = 0;
let refreshInProgress = false;

function showError(text) {
    message.textContent = text;
    message.hidden = false;
}

function clearError() {
    message.textContent = "";
    message.hidden = true;
}

function formatDateTime(dateTime) {
    return new Intl.DateTimeFormat("da-DK", {
        dateStyle: "medium",
        timeStyle: "short"
    }).format(new Date(dateTime));
}

async function fetchJson(url, errorMessage) {
    const response = await fetch(url);
    if (!response.ok) {
        throw new Error(errorMessage);
    }
    return response.json();
}

function renderActivities() {
    activityList.replaceChildren();

    if (activities.length === 0) {
        activityList.append("Der er ingen aktiviteter at vise.");
        return;
    }

    for (const activity of activities) {
        const button = document.createElement("button");
        button.type = "button";
        button.className = "organizer-activity";
        button.classList.toggle("selected", String(activity.id) === selectedActivityId);
        button.setAttribute("aria-pressed", String(String(activity.id) === selectedActivityId));

        const name = document.createElement("strong");
        name.textContent = activity.name;

        const time = document.createElement("span");
        time.textContent = `${formatDateTime(activity.startTime)} – ${formatDateTime(activity.endTime)}`;

        const capacity = document.createElement("small");
        capacity.textContent =
            `Kapacitet: ${activity.capacity} · Bekræftede: ${activity.confirmedRegistrations} · Ledige: ${activity.availablePlaces}`;

        button.append(name, time, capacity);
        button.addEventListener("click", () => selectActivity(activity.id));
        activityList.append(button);
    }
}

async function loadParticipants(activityId, showLoading = false) {
    const requestId = ++participantRequestId;
    if (showLoading) {
        participantList.replaceChildren("Indlæser deltagere …");
        cancelledList.replaceChildren("Indlæser afmeldte deltagere …");
        waitlistList.replaceChildren("Indlæser venteliste …");
    }

    const encodedActivityId = encodeURIComponent(activityId);
    const [participants, cancelledParticipants, waitlistedParticipants] = await Promise.all([
        fetchJson(
            `/api/activities/${encodedActivityId}/participants`,
            "Deltagerlisten kunne ikke indlæses."
        ),
        fetchJson(
            `/api/activities/${encodedActivityId}/cancelled-participants`,
            "Listen over afmeldte deltagere kunne ikke indlæses."
        ),
        fetchJson(
            `/api/activities/${encodedActivityId}/waitlist`,
            "Ventelisten kunne ikke indlæses."
        )
    ]);

    if (requestId !== participantRequestId || String(activityId) !== selectedActivityId) {
        return;
    }

    renderParticipants(
        participantList,
        participants,
        "Ingen bekræftede deltagere er tilmeldt denne aktivitet.",
        "Bekræftet plads",
        "confirmed-status",
        false,
        true
    );
    renderParticipants(
        cancelledList,
        cancelledParticipants,
        "Ingen deltagere har meldt afbud til denne aktivitet.",
        "Afmeldt",
        "cancelled-status"
    );
    renderParticipants(
        waitlistList,
        waitlistedParticipants,
        "Ventelisten er tom.",
        "Afventer plads",
        "waitlisted-status",
        true
    );
}

function renderParticipants(
    list,
    participants,
    emptyMessage,
    statusLabel,
    statusClass,
    showPosition = false,
    allowCancellation = false
) {
    list.replaceChildren();
    if (participants.length === 0) {
        list.append(emptyMessage);
        return;
    }

    participants.forEach((participant, index) => {
        const card = document.createElement("article");
        card.className = "participant-card";

        const status = document.createElement("span");
        const displayedStatus = showPosition
            ? ({
                AWAITING_CONTACT: "Afventer kontakt",
                AWAITING_RESPONSE: "Afventer svar"
            }[participant.offerStatus] || statusLabel)
            : statusLabel;
        status.className = `participant-status ${statusClass}`;
        if (showPosition && participant.offerStatus === "AWAITING_CONTACT") {
            status.classList.add("offer-contact-status");
        } else if (showPosition && participant.offerStatus === "AWAITING_RESPONSE") {
            status.classList.add("offer-response-status");
        }
        status.textContent = displayedStatus;
        card.append(status);

        if (showPosition) {
            const position = document.createElement("span");
            position.className = "waitlist-position";
            position.textContent = `Plads ${index + 1} på ventelisten`;
            card.append(position);
        }

        if (showPosition && participant.offerStatus === "AWAITING_CONTACT") {
            const reservation = document.createElement("p");
            reservation.className = "offer-pending";
            reservation.textContent = "Reserveret · afventer kontakt";
            card.append(reservation);
        } else if (showPosition && participant.offerStatus === "AWAITING_RESPONSE") {
            const offered = document.createElement("p");
            offered.className = "offer-deadline";
            offered.textContent = participant.responseDeadline
                ? `Tilbud givet ${formatDateTime(participant.offerGivenAt)} · svarfrist ${formatDateTime(participant.responseDeadline)}`
                : "Tilbud givet · svar afventes";
            card.append(offered);
        }

        const name = document.createElement("h3");
        name.textContent = participant.name;

        const email = document.createElement("p");
        email.textContent = participant.email;
        card.append(name, email);

        if (participant.phoneNumber) {
            const phone = document.createElement("p");
            phone.textContent = `Telefon: ${participant.phoneNumber}`;
            card.append(phone);
        }

        if (allowCancellation) {
            const cancelButton = document.createElement("button");
            cancelButton.type = "button";
            cancelButton.className = "btn btn-secondary cancel-registration";
            cancelButton.textContent = "Registrér afbud";
            cancelButton.addEventListener("click", () => {
                cancelRegistration(participant.registrationId, participant.name);
            });
            card.append(cancelButton);
        }

        if (showPosition && participant.offerStatus === "AWAITING_CONTACT") {
            const offerButton = document.createElement("button");
            offerButton.type = "button";
            offerButton.className = "btn btn-secondary";
            offerButton.textContent = "Registrér tilbud som givet";
            offerButton.addEventListener("click", () => {
                markOfferAsGiven(participant.registrationId, participant.name);
            });
            card.append(offerButton);
        }

        list.append(card);
    });
}

function getCsrfToken() {
    const token = document.querySelector('input[name="_csrf"]')?.value;
    if (!token) {
        throw new Error("Sikkerhedstoken mangler. Genindlæs siden, og prøv igen.");
    }
    return token;
}

async function cancelRegistration(registrationId, participantName) {
    if (!window.confirm(`Registrér afbud for ${participantName}?`)) {
        return;
    }

    try {
        clearError();
        const activityId = encodeURIComponent(selectedActivityId);
        const encodedRegistrationId = encodeURIComponent(registrationId);
        const response = await fetch(
            `/api/activities/${activityId}/participants/${encodedRegistrationId}/cancel`,
            {
                method: "POST",
                headers: {"Content-Type": "application/x-www-form-urlencoded;charset=UTF-8"},
                body: new URLSearchParams({_csrf: getCsrfToken()})
            }
        );
        if (!response.ok) {
            throw new Error("Afmeldingen kunne ikke registreres.");
        }
        await refreshOverview();
        clearError();
    } catch (error) {
        console.error("Could not cancel activity registration:", error);
        showError(error.message || "Afmeldingen kunne ikke registreres.");
    }
}

async function markOfferAsGiven(registrationId, participantName) {
    if (!window.confirm(`Har du kontaktet ${participantName} og givet tilbuddet?`)) {
        return;
    }

    try {
        clearError();
        const activityId = encodeURIComponent(selectedActivityId);
        const encodedRegistrationId = encodeURIComponent(registrationId);
        const response = await fetch(
            `/api/activities/${activityId}/participants/${encodedRegistrationId}/offer-given`,
            {
                method: "POST",
                headers: {"Content-Type": "application/x-www-form-urlencoded;charset=UTF-8"},
                body: new URLSearchParams({_csrf: getCsrfToken()})
            }
        );
        if (!response.ok) {
            throw new Error("Tilbuddet kunne ikke registreres.");
        }
        await refreshOverview();
        clearError();
    } catch (error) {
        console.error("Could not register that the offer was given:", error);
        showError(error.message || "Tilbuddet kunne ikke registreres.");
    }
}

async function selectActivity(activityId) {
    selectedActivityId = String(activityId);
    const activity = activities.find(item => String(item.id) === selectedActivityId);
    selectedActivityLabel.textContent = activity
        ? `${activity.name} · ${formatDateTime(activity.startTime)} – ${formatDateTime(activity.endTime)}`
        : "Valgt aktivitet";
    renderActivities();

    try {
        clearError();
        await loadParticipants(activityId, true);
    } catch (error) {
        console.error("Could not load activity participants:", error);
        showError(error.message || "Deltagerlisten kunne ikke indlæses.");
    }
}

async function refreshOverview() {
    const previousSelection = selectedActivityId;
    activities = await fetchJson("/api/activities", "Aktiviteterne kunne ikke indlæses.");
    renderActivities();

    if (previousSelection && activities.some(item => String(item.id) === previousSelection)) {
        await loadParticipants(previousSelection);
    } else if (previousSelection) {
        selectedActivityId = null;
        selectedActivityLabel.textContent = "Vælg en aktivitet for at se dens deltagere.";
        participantList.replaceChildren("Den valgte aktivitet findes ikke længere.");
        cancelledList.replaceChildren("Den valgte aktivitet findes ikke længere.");
        waitlistList.replaceChildren("Den valgte aktivitet findes ikke længere.");
        renderActivities();
    }
}

async function refreshOrganizerPage() {
    if (refreshInProgress) {
        return;
    }

    refreshInProgress = true;
    try {
        await refreshOverview();
        clearError();
    } catch (error) {
        console.error("Could not refresh organizer overview:", error);
        showError(error.message || "Oversigten kunne ikke opdateres.");
    } finally {
        refreshInProgress = false;
    }
}

refreshOrganizerPage();
window.setInterval(refreshOrganizerPage, refreshIntervalMs);
