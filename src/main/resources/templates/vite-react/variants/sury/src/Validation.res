// Form input validation for the greet form using sury. `App.res` calls
// `parseGreetForm` on submit to catch empty / oversized names before they
// hit the network.
type greetForm = {name: string}

let greetFormSchema: S.t<greetForm> = S.object(s => {
  name: s.field(
    "name",
    S.string
    ->S.trim
    ->S.minLength(1, ~message="Name cannot be empty")
    ->S.maxLength(80, ~message="Name cannot exceed 80 characters"),
  ),
})

let parseGreetForm = (name: string): result<greetForm, string> =>
  {"name": name}->S.parseAsResult(~to=greetFormSchema)->Result.mapError(err => err.message)
