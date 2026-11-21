# REPULSE and Nutrition Journal integration

REPULSE owns completed workouts and active-energy estimates. Nutrition Journal owns intake and profile measurements. Share only fields the user enables. Keep intake kcal, estimated active expenditure, and total energy as distinct values.

## Android exchange

Use user-authorized Health Connect access. REPULSE writes one completed exercise session and, if available, one active-calorie record using deterministic IDs derived from the workout ID. Use monotonic record revisions for corrections, and delete app-owned records after a confirmed deletion. Never write total calories as active calories. Nutrition Journal should read supported session and energy records through an Android adapter alongside its existing iOS adapter.

Nutrition Journal imports sessions keyed by source and origin ID with a persisted cursor and reread window. Keep REPULSE records read-only in the journal and carry them through the journal’s existing encrypted sync. Match active energy to the session and never add it again when producing a daily total from an aggregate. Keep conflicts with existing manual or other-provider records visible for review.

REPULSE can read user-authorized weight records for estimates, with a dated source label and manual override. Steps, sleep and heart-rate summaries can be enabled independently once each data type has an explicit product use. Do not forward routes, food diary entries, or unrelated health records through this exchange.

## Location sharing

REPULSE can open the Android share sheet with a recent phone GPS fix during a workout. The location is held in memory and the user picks the recipient. Remote live location tracking, location history and safety check-ins are separate opt-in features.

## Verification

Cover duplicate imports, edit and delete propagation, permission denial and revocation, manual override, offline retries, and one stable ID for a watch workout synced to REPULSE phone and then imported in Nutrition Journal. Validate on the Pixel and verify the journal's iPhone sync with a synthetic workout before using personal data.
