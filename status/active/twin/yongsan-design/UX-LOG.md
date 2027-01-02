# Yongsan onboarding: UX log

One new store, set up through the web app by a tenant admin (Bob's sign-in, Claude at the keyboard) in the Decathlon demo account on dev.m8trx.com. Every snag is written down as met. **High** = wrong or lost data, or a step that cannot be done. **Medium** = slow or confusing. **Low** = polish.

## Progress

| Step | When (KST) | Result |
|---|---|---|
| Create the site | 2027-01-02 17:12 | Done. Decathlon Yongsan, id `4283d78d-b32a-43de-892b-710268da1446`. Name, address, city, postcode, pin and time zone read back right. |
| Spaces | | Not started |
| Staff | | Not started |

Address and hours come from Decathlon Korea's store page: 55 Hangang-daero 23-gil, I'Park Mall Fashion Park, 5th floor; Sunday to Thursday 10:30 to 20:30, Friday and Saturday 10:30 to 21:00.

## What worked well

- The Korean street address was found as typed, and the pin landed on the mall.
- State, country and postcode filled themselves in.
- The store got its price zone (KR, won) by itself.
- The whole form fits on one screen.

## Snags and improvements

| # | Where | What happened | Level | Suggestion |
|---|---|---|---|---|
| 1 | New Site | Opening hours are asked for and then lost. We typed 10:30 to 20:30; the form does not send them (read in the page's code), and the site's page shows no hours anywhere. | High | Save them, and show them on the site's page. |
| 2 | New Site | One opening and one closing time for the whole week. Yongsan closes later on Friday and Saturday. No holidays either. | Medium | Hours per day, plus closed days. |
| 3 | New Site | No choice of store, office or warehouse. "Site type" offers only Managed and External / Ghost, which a store manager would not understand. | High | Core has built this (services 759, web 415, not merged). Explain or hide Managed / External. |
| 4 | New Site | City stayed blank for a Seoul address; Seoul went into State / Province only. | Medium | Copy it to City where the city is the province (Seoul, Busan). |
| 5 | New Site | Typing the store's name in Address gives no suggestions and no message. Only a street address works. | Medium | Search by place name too, or say "no match, type the street address". |
| 6 | New Site | The address was typed in Korean and saved in English. | Low | Keep both, or follow the site's language. |
| 7 | New Site | Nowhere to enter the floor or unit in a mall ("5F"), a phone number or a store code. | Medium | A second address line and a store code. The code is what other systems call the store. |
| 8 | New Site | Create took more than 3 seconds with only a small spinner. | Low | Say "Creating the site". The button is locked meanwhile, which is right. |
| 9 | After creating | You stay on the list. Nothing says what to do next: spaces, floor, products, staff. | High | Open the new site with a short setup checklist. |
| 10 | Site page | It says ACTIVE with no space, no staff and no stock. | Medium | A "Setting up" state until it is ready. |
| 11 | Top bar | Opening Yongsan changed the site choice from "Decathlon Busan" to "2 sites", while the space beside it still said "Sales Floor", which Yongsan does not have. | Medium | Switch to the site opened, or leave the choice alone. |
| 12 | Menu | Sites are under both "Sites" and "Manage, Site setup". Opening one from Site setup moved us to the other, and the Manage menu closed. | Medium | One place for sites. |
| 13 | Site list | The time zone is cut off and Status, Spaces and Created are off the right side, with no sign of more columns. | Low | Shorten the address, keep status in view. |
| 14 | Site page | Name and time zone can be edited on both Overview and Settings. | Low | One place. |
| 15 | Site page, Activity | One creation shows as three entries: "Site added" twice and "Site updated". | Low | Show one. |
| 16 | Site page, Settings | "Editing arrives in a later slice, set through the platform API for now. Nothing here saves." A customer should not read this. | Medium | Hide it until it works. |
| 17 | Add Space | Asks for name, floor and size only. Nothing marks a back room, which is where deliveries go. | High | A choice of Sales floor or Back room. |
| 18 | Add User | The button says Add User, the form says Invite User. It takes one person at a time by email, and there is no way here to add someone who already works at another site. | Medium | Pick existing people, and invite several at once. |
| 19 | Add User | The form does not say which site the person will join. | Low | "Invite to Decathlon Yongsan". |

Numbers 17 to 19 come from opening the forms and closing them; nothing was sent.
