FROM node:22-alpine
WORKDIR /app
COPY package.json ./
RUN npm install --omit=dev --no-audit --no-fund
COPY src ./src
USER node
ENV DB_PATH=/data/expanda.db PORT=8080
EXPOSE 8080
CMD ["node", "--no-warnings", "src/server.mjs"]
