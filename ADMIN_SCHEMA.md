# Liya Baby ↔ Admin App (`com.admin.Liya`) Firebase RTDB Schema

Firebase Project: **`assistant-8975e`**
Database URL: `https://assistant-8975e-default-rtdb.firebaseio.com`
Main App Package: **`com.sayem.ai.my`**
Admin App Package: **`com.admin.Liya`**
Verified Owner Email: **`tsayem439@gmail.com`**

## 1. Global Controls (`sayem_ai/config/`)
| Key | Type | Default | Description |
|---|---|---|---|
| `api_key` | String | — | Default Gemini API Key (`AQ.` Auth Key or `AIza...`) |
| `youtube_api_key` | String | — | YouTube Data API key |
| `model` | String | `gemini-3.8-flash` | Active default Gemini model |
| `voice` | String | `Zephyr` | Default Live voice name |
| `system_prompt` | String | — | Global base personality instruction |
| `owner_email` | String | `tsayem439@gmail.com` | Verified Owner email (always immune to blocks) |
| `owner_phone` | String | `+8809658488624` | Owner contact phone |
| `owner_telegram` | String | `@sayemvai1234` | Owner Telegram handle |
| `allow_custom_user_key` | Boolean | `true` | Allow users to save their own API key |
| `maintenance_mode` | Boolean | `false` | Shows Full-Screen Maintenance lock for non-owners |
| `app_disabled` | Boolean | `false` | Remotely locks & closes app with "Exit App" button |
| `force_close_app` | Boolean | `false` | Alias of `app_disabled` |
| `block_all_users` | Boolean | `false` | Blocks ALL non-owner users immediately (Full-Screen lock) |
| `global_blocked_message` | String | — | Custom message displayed on Full-Screen lock overlay |
| `announcement` | String | — | Live top banner shown to all users |
| `models` | List/Map | — | Available Gemini model IDs for the picker |

## 2. Per-User Controls (`sayem_ai/users/{uid}/profile/`)
| Key | Type | Written By | Description |
|---|---|---|---|
| `email` | String | Main App | Google account email |
| `first_name` / `last_name` / `full_name` | String | Main App | Display name |
| `photo_url` | String | Main App | Google profile photo URL |
| `last_seen` | Long (ms) | Main App | Last sync timestamp |
| `app_version` | String | Main App | App version (`1.1`) |
| `blocked` | Boolean | Admin App | Block this specific user (Full-Screen overlay) |
| `blocked_reason` | String | Admin App | Custom reason shown to blocked user |
| `nickname` | String | Admin App | What Liya calls this user |
| `user_identity` / `relation` | String | Admin App | Identity/relation (e.g. ছোট ভাই, বড় আপু, শিক্ষক, বন্ধু) |
| `custom_tone` / `how_to_talk` | String | Admin App | Exact tone/style instructions for talking to this user |
| `admin_note` | String | Admin App | Private behavior rule for Liya about this user |
| `allow_phone_control` | Boolean | Admin App | `false` disables ALL phone-control tools (calls, SMS, WhatsApp, screen, settings) |
| `allow_live_voice` | Boolean | Admin App | `false` blocks Gemini Live voice mode for this user |
| `allow_custom_key` | Boolean | Admin App | Optional per-user override for custom API key |

## 3. Owner Inbox (`sayem_ai/inbox_for_sayem/{pushId}/`)
- `sender_name`, `sender_email`, `message`, `category`, `timestamp`, `read`
