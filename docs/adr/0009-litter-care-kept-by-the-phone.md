# ADR 0009: What a litter box cannot say is kept by the phone

Status: accepted (2026-12-23; issue #155)

## Context

Emptying a litter box takes hands before and after it: a new bag, PetKit's magnetic remover
clipped on the sifter, then taken off. No box reports any of it (Gamso/petkit-local#197), and the
server only knows the cycle. Maintenance is reported, but nobody reminds the user of it: the
server has no such alert, and a box left in maintenance cleans nothing.

Until now the phone kept nothing of its own about a device: Room is a cache of the server
(ADR 0002), and everything in the background came through the notification socket (ADR 0007).

## Decision

- The phone keeps, per device, what only it knows: an emptying asked for or seen and not yet
  closed by "Done", whether one was completed from here, and the maintenance already reminded of
  (`LitterCareRepository`, in DataStore). It belongs to the server it was learned from and goes
  with it. It is not a cache, so it is not in Room, and never stands in for a report: every
  state shown still comes from the server.
- A request without a report is said as such ("Request sent"), and after 60 seconds that the box
  did not confirm. That delay is the app's own; the server has no notion of it.
- The maintenance reminder is local: one inexact Android alarm at the start the server gives plus
  30 minutes, which needs no permission. Before showing it the app asks the server again; if it
  cannot, the notification says so. It follows the app's notifications switch.
- The guide is offered only for models whose manual was read, in a table that cites its source.

## Consequences

- Two phones do not share it: each has its own reminder to take the remover off, and its own
  short confirmation. Sharing it would take a field on the server.
- A maintenance entered from the box's own buttons is reminded of only if the app was open, or
  opened, meanwhile: the notification socket carries no device state. An alert from the server
  would cover that case, and could then replace this one.
