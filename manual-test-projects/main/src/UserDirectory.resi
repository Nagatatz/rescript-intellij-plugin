// The representation and the lookup helper are private.
type t

let make: array<ImpactSamples.user> => t
let greeting: (t, int) => option<string>
