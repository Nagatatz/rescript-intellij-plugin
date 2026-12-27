/** Public interface */
type wrapper<'item> = Box('item)
let greet: (~user: string, ~active: bool=?) => string
let route: option<string> => string
