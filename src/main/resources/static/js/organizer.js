const activityList = document.querySelector("#activity-list");
const participantList = document.querySelector("#participant-list");
const cancelledList = document.querySelector("#cancelled-list");
const waitlistList = document.querySelector("#waitlist-list");
const reservationList = document.querySelector("#reservation-list");
const offerHistoryList = document.querySelector("#offer-history-list");
const selectedActivityLabel = document.querySelector("#selected-activity-label");
const message = document.querySelector("#organizer-message");
const confirmationDialog = document.querySelector("#organizer-confirmation-dialog");
const confirmationMessage = document.querySelector("#organizer-confirmation-message");
const confirmationCancelButton = document.querySelector("#organizer-confirmation-cancel");
const confirmationAcceptButton = document.querySelector("#organizer-confirmation-accept");
confirmationCancelButton.addEventListener("click", () => confirmationDialog.close("cancel"));
confirmationAcceptButton.addEventListener("click", () => confirmationDialog.close("confirm"));

const refreshIntervalMs = 15000;
let activities = [];
let selectedActivityId = null;
let participantRequestId = 0;
let refreshInProgress = false;

function showError(text) {
    message.textContent = text;
    message.hidden = false;
}

async function respondToOffer(registrationId, participantName, responseType) {
    const accepting = responseType === "accept";
    const action = accepting ? "accepteret" : "afslået";
    if (!await confirmAction(
        `Har ${participantName} faktisk ${action} tilbuddet?`,
        accepting ? "Registrér accept" : "Registrér afslag"
    )) {
        return;
    }

    try {
        clearError();
        const activityId = encodeURIComponent(selectedActivityId);
        const encodedRegistrationId = encodeURIComponent(registrationId);
        const response = await fetch(
            `/api/activities/${activityId}/participants/${encodedRegistrationId}/offer/${responseType}`,
            {
                method: "POST",
                headers: {"Content-Type": "application/x-www-form-urlencoded;charset=UTF-8"},
                body: new URLSearchParams({_csrf: getCsrfToken()})
            }
        );
        if (response.status === 409) {
            await refreshOverview();
            throw new Error("Tilbudsfristen er udløbet; tilbuddet kan ikke længere besvares.");
        }
        if (!response.ok) {
            throw new Error("Deltagerens svar kunne ikke registreres.");
        }
        await refreshOverview();
        clearError();
    } catch (error) {
        console.error("Could not register offer response:", error);
        showError(error.message || "Deltagerens svar kunne ikke registreres.");
    }
}

function clearError() {
    message.textContent = "";
    message.hidden = true;
}

function confirmAction(text, actionLabel) {
    confirmationMessage.textContent = text;
    confirmationAcceptButton.textContent = actionLabel;
    confirmationDialog.returnValue = "";

    return new Promise(resolve => {
        confirmationDialog.addEventListener("close", () => {
            resolve(confirmationDialog.returnValue === "confirm");
        }, {once: true});
        confirmationDialog.showModal();
        confirmationCancelButton.focus();
    });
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
            `Kapacitet: ${activity.capacity} · Bekræftede: ${activity.confirmedRegistrations} · ` +
            `Manuelt reserverede: ${activity.manualReservations} · Ledige: ${activity.availablePlaces}`;
        const timeToStart = new Date(activity.startTime).getTime() - Date.now();
        if (timeToStart >= 0 && timeToStart < 24 * 60 * 60 * 1000) {
            const notice = document.createElement("small");
            notice.textContent = "Mindre end 24 timer: håndtér frigivne pladser manuelt.";
            capacity.append(document.createElement("br"), notice);
        }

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
        reservationList.replaceChildren("Indlæser manuelt reserverede pladser …");
        offerHistoryList.replaceChildren("Indlæser tilbudshistorik …");
    }

    const encodedActivityId = encodeURIComponent(activityId);
    const [participants, cancelledParticipants, waitlistedParticipants, manualReservations, offerHistory] = await Promise.all([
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
        ),
        fetchJson(
            `/api/activities/${encodedActivityId}/manual-reservations`,
            "Listen over manuelt reserverede pladser kunne ikke indlæses."
        ),
        fetchJson(
            `/api/activities/${encodedActivityId}/offers/history`,
            "Tilbudshistorikken kunne ikke indlæses."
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
    renderManualReservations(manualReservations);
    renderOfferHistory(offerHistory);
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

        if (showPosition && ["NONE", "AWAITING_CONTACT"].includes(participant.offerStatus)) {
            const assignButton = document.createElement("button");
            assignButton.type = "button";
            assignButton.className = "btn btn-secondary";
            assignButton.textContent = "Tildel plads manuelt";
            assignButton.addEventListener("click", () => {
                updateManualReservation(
                    participant.registrationId,
                    "manual-reserve",
                    participant.offerStatus === "AWAITING_CONTACT"
                        ? `Erstat det endnu ikke afgivne standardtilbud til ${participant.name} med en manuel reservation?`
                        : `Tildel en manuelt reserveret plads til ${participant.name}?`
                );
            });
            card.append(assignButton);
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

        if (showPosition && participant.offerStatus === "AWAITING_RESPONSE") {
            const acceptButton = document.createElement("button");
            acceptButton.type = "button";
            acceptButton.className = "btn btn-primary";
            acceptButton.textContent = "Registrér accept";
            acceptButton.addEventListener("click", () => {
                respondToOffer(participant.registrationId, participant.name, "accept");
            });
            const declineButton = document.createElement("button");
            declineButton.type = "button";
            declineButton.className = "btn btn-secondary";
            declineButton.textContent = "Registrér afslag";
            declineButton.addEventListener("click", () => {
                respondToOffer(participant.registrationId, participant.name, "decline");
            });
            card.append(acceptButton, declineButton);
        }

        list.append(card);
    });
}

function renderOfferHistory(offers) {
    offerHistoryList.replaceChildren();
    if (offers.length === 0) {
        offerHistoryList.append("Der er ingen afsluttede tilbud.");
        return;
    }

    const statusLabels = {
        ACCEPTED: "Accepteret",
        DECLINED: "Afslået",
        EXPIRED: "Udløbet"
    };
    offers.forEach(offer => {
        const card = document.createElement("article");
        card.className = "participant-card";
        const status = document.createElement("span");
        status.className = "participant-status";
        status.textContent = statusLabels[offer.offerStatus] || offer.offerStatus;
        const name = document.createElement("h3");
        name.textContent = offer.name;
        const email = document.createElement("p");
        email.textContent = offer.email;
        card.append(status, name, email);
        if (offer.offerGivenAt) {
            const offeredAt = document.createElement("p");
            offeredAt.textContent = `Tilbud givet ${formatDateTime(offer.offerGivenAt)}`;
            card.append(offeredAt);
        }
        offerHistoryList.append(card);
    });
}

function renderManualReservations(reservations) {
    reservationList.replaceChildren();
    if (reservations.length === 0) {
        reservationList.append("Ingen manuelt reserverede pladser.");
        return;
    }

    reservations.forEach(participant => {
        const card = document.createElement("article");
        card.className = "participant-card";
        const status = document.createElement("span");
        status.className = "participant-status reserved-status";
        status.textContent = "Afventer deltagerens accept";
        const name = document.createElement("h3");
        name.textContent = participant.name;
        const email = document.createElement("p");
        email.textContent = participant.email;
        card.append(status, name, email);

        const acceptButton = document.createElement("button");
        acceptButton.type = "button";
        acceptButton.className = "btn btn-primary";
        acceptButton.textContent = "Bekræft deltagers accept";
        acceptButton.addEventListener("click", () => {
            updateManualReservation(
                participant.registrationId,
                "accept",
                `Har ${participant.name} faktisk accepteret pladsen?`
            );
        });
        const releaseButton = document.createElement("button");
        releaseButton.type = "button";
        releaseButton.className = "btn btn-secondary";
        releaseButton.textContent = "Frigiv plads";
        releaseButton.addEventListener("click", () => {
            updateManualReservation(
                participant.registrationId,
                "release",
                `Frigiv pladsen til ${participant.name}, og sæt deltageren tilbage på ventelisten?`
            );
        });
        card.append(acceptButton, releaseButton);
        reservationList.append(card);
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
    if (!await confirmAction(`Registrér afbud for ${participantName}?`, "Registrér afbud")) {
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

async function updateManualReservation(registrationId, action, confirmation) {
    const actionLabels = {
        "manual-reserve": "Tildel plads",
        accept: "Bekræft accept",
        release: "Frigiv plads"
    };
    if (!await confirmAction(confirmation, actionLabels[action])) {
        return;
    }

    try {
        clearError();
        const activityId = encodeURIComponent(selectedActivityId);
        const encodedRegistrationId = encodeURIComponent(registrationId);
        const response = await fetch(
            `/api/activities/${activityId}/${action === "manual-reserve" ? "waitlist" : "manual-reservations"}/${encodedRegistrationId}/${action}`,
            {
                method: "POST",
                headers: {"Content-Type": "application/x-www-form-urlencoded;charset=UTF-8"},
                body: new URLSearchParams({_csrf: getCsrfToken()})
            }
        );
        if (!response.ok) {
            throw new Error("Den manuelle pladshåndtering kunne ikke gennemføres.");
        }
        await refreshOverview();
        clearError();
    } catch (error) {
        console.error("Could not update manual activity reservation:", error);
        showError(error.message || "Den manuelle pladshåndtering kunne ikke gennemføres.");
    }
}

async function markOfferAsGiven(registrationId, participantName) {
    if (!await confirmAction(`Har du kontaktet ${participantName} og givet tilbuddet?`, "Registrér tilbud")) {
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
            throw new Error(response.status === 409
                ? "Der er mindre end 24 timer til aktiviteten. Pladsen håndteres manuelt."
                : "Tilbuddet kunne ikke registreres.");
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
        reservationList.replaceChildren("Den valgte aktivitet findes ikke længere.");
        offerHistoryList.replaceChildren("Den valgte aktivitet findes ikke længere.");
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
