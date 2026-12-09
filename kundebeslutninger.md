# Kundebeslutninger

## KB-34 — Afbud og tilbud om frigivne pladser

**Dato:** 1. december 2026  
**Kunde:** Tina Fresco  
**Status:** Godkendt til første leverance

### Kundebeslutninger

1. Tina godkender, at afbud registreres af en administrator som første leverance. Deltageren kontakter Tina eller en medarrangør; deltagerne tilmelder sig fortsat uden login.
2. Tina godkender manuel kontakt til deltagere med tilbud om frigivne pladser.
3. Afmeldte deltagere skal have en tydelig status, som kan ses i administrationsoversigten.
4. Administratoren skal kunne se tilbudsstatus og svarfrist for pladstilbud.
5. Et tilbud udløber automatisk efter 24 timer, regnet fra det tidspunkt hvor Tina registrerer, at deltageren faktisk er kontaktet og tilbuddet givet.
6. Systemet udpeger automatisk næste berettigede deltager ved afslag eller udløb.
7. Kontakt til den næste deltager foregår fortsat manuelt; systemet må ikke markere deltageren kontaktet eller starte svarfristen ved blot at udpege vedkommende.
8. En reserveret plads må ikke samtidig tildeles eller bekræftes til andre; samlet bekræftet kapacitet plus aktive reservationer må aldrig overstige aktivitetens kapacitet.
9. Ved mindre end 24 timer til aktivitetens start anvendes manuel håndtering af den ledige plads.
10. Deltagerlogin, personlige oversigtssider, selvbetjent afmelding, personlige e-mail-links, automatisk e-mailafsendelse og deltagerens direkte digitale accept/afslag udskydes fra denne leverance.

### Tekniske præciseringer (designforslag, ikke særskilte kundebeslutninger)

- Brug eksisterende venteliste- og tilmeldingsmodel, hvor det er hensigtsmæssigt; undgå unødvendige nye entiteter.
- De logiske tilbudstilstande er `AFVENTER_KONTAKT`, `AFVENTER_SVAR` og `AFSLUTTET`. De beskriver flowet og kræver ikke i sig selv bestemte databasenavne eller en ny model.
- Den eksisterende kode bruger `RegistrationStatus.CONFIRMED`, `WAITLISTED` og `CANCELLED`. I issues bruges de tilsvarende danske forretningsbegreber `BEKRAEFTET`, venteliste og `AFMELDT`; endelig mapping følger den eksisterende model, ikke et krav om nye enumværdier.
- Automatisk udløb kan eksempelvis implementeres med Spring Scheduling. En injiceret `Clock` eller tilsvarende kontrollerbar tidskilde anbefales til tests.
- Reservationer, kapacitetsberegning og svar-/udløbsbehandling skal være transaktions- og samtidighedssikre.

### Relaterede issues

- US-05 — Registrér afbud og frigiv pladser.
- US-06 — Tilbud og reservation af ledige pladser.
- US-06-S1 — Reservationer og administration af pladstilbud.
- US-06-S2 — Accept, afslag og automatisk udløb.
- US-07 — Håndtér ventelister manuelt.