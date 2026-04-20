# Java MySQL Chatbot

This project includes:

- Login and registration with Java + MySQL
- ChatGPT-style chat interface using HTML, CSS, and JavaScript
- Predefined chatbot replies
- Optional AI API integration using `OPENAI_API_KEY`

## Project structure

- `backend/ChatServer.java`
- `frontend/index.html`
- `frontend/style.css`
- `frontend/script.js`
- `database/schema.sql`
- `jar/mysql-connector-j-9.6.0.jar`

## Database setup

Run this SQL in MySQL:

```sql
SOURCE C:/Users/hp/Desktop/aichatbot/database/schema.sql;
```

Or create the `chatbot` database manually and run the file contents.

## Environment variables

Optional environment variables for backend:

```powershell
$env:DB_URL="jdbc:mysql://localhost:3306/chatbot"
$env:DB_USER="root"
$env:DB_PASSWORD="your_mysql_password"
$env:OPENAI_API_KEY="your_api_key"
$env:OPENAI_MODEL="gpt-5.2"
```

## Compile

```powershell
javac -cp ".;jar/mysql-connector-j-9.6.0.jar" backend/ChatServer.java
```

## Run

```powershell
java -cp ".;jar/mysql-connector-j-9.6.0.jar" backend.ChatServer
```

Open `frontend/index.html` in a browser after the server starts.

## Demo login

- Email: `demo@chat.com`
- Password: `123456`
