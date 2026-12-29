// Consumers can format a contact without depending on the record layout.
type t

let make: (string, string) => t
let fullName: t => string
