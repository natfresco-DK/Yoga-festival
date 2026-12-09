export function buildRegistrationResultMessage(activityRegistrations, getActivityName) {
    if (!Array.isArray(activityRegistrations) || activityRegistrations.length === 0) {
        throw new Error("The server did not return any activity registration results");
    }

    const activityStatuses = activityRegistrations.map(registration => {
        if (registration.status !== "CONFIRMED" && registration.status !== "WAITLISTED") {
            throw new Error(`Unexpected activity registration status: ${registration.status}`);
        }

        const statusText = registration.status === "CONFIRMED"
            ? "bekræftet tilmelding"
            : "på venteliste (ikke bekræftet)";
        return `${getActivityName(String(registration.activityId))}: ${statusText}`;
    });

    return {
        message: `Deltageren er registreret på festivalen. Status for valgte aktiviteter: ${activityStatuses.join("; ")}.`,
        hasWaitlistedActivities: activityRegistrations.some(
            registration => registration.status === "WAITLISTED"
        )
    };
}
