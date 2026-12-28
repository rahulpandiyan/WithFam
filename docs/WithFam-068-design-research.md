# WithFam 0.6.8 design notes

## Sign-in and visual design

The [official Android Compose samples](https://github.com/android/compose-samples) include Jetsnack, a useful example of a custom design system. [Jetpack Compose Login Sample](https://github.com/Ryuk-C/Jetpack-Compose-Login-Sample) is a reference for login and registration screens. WithFam keeps its existing Compose navigation and Firebase backend. No third-party template code was imported.

The welcome map, saved places and section illustrations use original Android vectors with a shared ink outline and coral accents. The [Google mark](https://developers.google.com/identity/images/g-logo.png) is used for the Google sign-in control. See [Google branding guidelines](https://developers.google.com/identity/branding-guidelines).

[Firebase Authentication on Android](https://firebase.google.com/docs/auth/android/google-signin) and [Android Credential Manager](https://developer.android.com/identity/sign-in/credential-manager-siwg-implementation) guide sign-in. Register the signing certificate for each distributed build and refresh the Firebase config when certificates change. Only the current pilot signing certificate was checked in this pass.

## Finding a place to meet

[Life360’s published plans](https://intl.life360.com/plans-pricing) provided a comparison for family location and alerts. The feature list does not establish that a feature is absent across all products. [MeetSpot](https://github.com/hunnya/MeetSpot) inspired the question of how to distribute travel across a group.

WithFam compares saved places locally. For each place, measure the straight-line distance to every recent location available on the map, then choose the place with the smallest maximum distance. One person counts once. A suggestion needs two distinct recent positions from different members and two saved places. No extra location requests, routing provider, contact uploads or new sharing grants are needed for this calculation.

A river or a one-way street can make the shortest straight-line option slower. Use the suggestion as a starting point. It is not a driving time estimate. Tap it to compare individual distances.
