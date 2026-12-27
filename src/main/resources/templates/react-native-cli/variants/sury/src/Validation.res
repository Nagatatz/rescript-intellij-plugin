// Runtime validation for new-todo input using sury. `App.res` calls
// `parseDraftTodo` to reject blank / too-long entries before they hit
// the list state.
type draftTodo = {text: string}

let draftTodoSchema: S.t<draftTodo> = S.object(s => {
  text: s.field(
    "text",
    S.string
    ->S.trim
    ->S.minLength(1, ~message="Todo cannot be empty")
    ->S.maxLength(120, ~message="Todo cannot exceed 120 characters"),
  ),
})

let parseDraftTodo = (text: string): result<draftTodo, string> =>
  {"text": text}->S.parseAsResult(~to=draftTodoSchema)->Result.mapError(err => err.message)
