# Travel Buddy

Notices when you fly, finds the flight number, and logs the trip to your
[Travel Buddy](https://davenn.com/travelbuddy.html) account. Unlike the other
apps here it is a native app, not a Trusted Web Activity, because a web page
cannot check the location in the background. Plain Java, no libraries.

## How it works

1. `WatchJob` wakes about every 15 minutes, takes one location and sleeps.
2. `Detector` looks for a jump too far and too fast to have been driven, waits
   for a second location to agree, and picks the airports at each end.
3. A notification asks **Final destination** or **Connection**. With no answer,
   leaving the airport means final and another flight means connection.
4. `Matcher` compares FlightAware's flights on that route with when the phone
   was last at one airport and first at the other. One fit is saved. More than
   one asks which. This happens at landing, then again later if the landing time
   has not been published yet.
5. `Drives` totals the driving before, between and after flights.
6. Back home, the trip closes and `Tracker` sends it to `ft_sync_trip`.
7. `TripActivity` shows camera photos from the trip's dates and hands the
   chosen ones to Google Photos, or anywhere else, through Android's share menu.

Locations stay on the phone and are deleted after a week, or when the trip
ends if that is later. `privacy.html` in davenndotcom promises this.

## Test the detection

`test/run.sh` plays made-up journeys through the detector on any computer with
Java 17. Add a case there for any flight it gets wrong.

## Build

`gradlew assembleDebug`, or open the folder in Android Studio.

## Setup on the phone

The app asks for each step: location "all the time", notifications, home, and
the davenn.com sign-in, and a FlightAware AeroAPI key for flight numbers. The
key is typed on the phone and never belongs in this public repo.

A lookup is one or two pages at 5 cents each, and FlightAware's Personal tier
includes $5 a month. The app stops at 80 pages a month. The Personal tier is for
personal use only, so publishing this app would need a different plan.

`assets/airports.txt` comes from [OurAirports](https://ourairports.com/data/)
(public domain) and [airportsdata](https://pypi.org/project/airportsdata/)
(MIT): `code|icao|city|country|lat|lon|time zone|L or M` for size.
