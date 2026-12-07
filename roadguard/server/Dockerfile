FROM node:22-alpine
ENV NODE_ENV=production
WORKDIR /app
COPY package*.json ./
RUN npm install --omit=dev
COPY server.js ./
RUN mkdir -p /data/roadguard-queue && chown -R node:node /data
USER node
VOLUME ["/data"]
EXPOSE 8080
CMD ["npm", "start"]
