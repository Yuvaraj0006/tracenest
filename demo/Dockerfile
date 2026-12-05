FROM node:20-alpine

WORKDIR /app
COPY generate-demo-traces.mjs verify-e2e.mjs ./

RUN addgroup -S tracenest && adduser -S -G tracenest tracenest \
    && chown -R tracenest:tracenest /app
USER tracenest

CMD ["node", "generate-demo-traces.mjs", "--register-services"]
