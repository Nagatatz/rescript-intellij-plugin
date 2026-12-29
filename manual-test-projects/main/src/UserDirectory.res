type t = array<ImpactSamples.user>

let make = (users: array<ImpactSamples.user>): t => users

let find = (users: t, id) =>
  users->Array.find(user => ImpactSamples.idOf(user) == id)

let greeting = (users, id) =>
  switch find(users, id) {
  | Some(user) => Some(ImpactSamples.greet(user))
  | None => None
  }
