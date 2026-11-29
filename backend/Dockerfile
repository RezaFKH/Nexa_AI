FROM node:22-alpine
WORKDIR /app
COPY package.json ./
RUN npm install --omit=dev
COPY schema.sql ./
COPY src ./src
EXPOSE 3000
CMD ["npm", "start"]
