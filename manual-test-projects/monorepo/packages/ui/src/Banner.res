let welcome = (first, last) =>
  Shared.Contact.make(first, last)->Shared.Contact.fullName->Hello.greet
